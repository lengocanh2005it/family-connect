package com.familyconnect.app.ui.chat.thread

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.isSyncCursorInvalid
import com.familyconnect.app.core.realtime.RealtimeDispatcher
import com.familyconnect.app.core.realtime.Refetch
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.repository.chatrepository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface ChatThreadUiState {
    data object Loading : ChatThreadUiState
    data class Failed(val error: ApiError) : ChatThreadUiState
    data class Ready(
        val conversationId: String,
        val myUserId: String,
        val messages: List<ChatItem>,
        /** Null when there are no older messages. */
        val olderCursor: String?,
        val loadingOlder: Boolean = false,
        val olderFailed: Boolean = false,
        /** Sender names by user id in a group chat; null in a DM, or until (or if) they could not be loaded. */
        val senderNames: Map<String, String>? = null,
    ) : ChatThreadUiState {
        /** The sender label above each of [messages], from [ChatTimeline.senderLabels]. */
        val senderLabels: List<String?> by lazy { ChatTimeline.senderLabels(messages, myUserId, senderNames) }
    }
}

/** A chat photo being fetched through the authenticated client (there is no public URL). */
internal sealed interface PhotoLoad {
    data object Loading : PhotoLoad
    class Loaded(val bytes: ByteArray) : PhotoLoad
    data object Failed : PhotoLoad
}

/** One conversation thread, group or DM: the same send, pagination and pending logic for both. */
@HiltViewModel
internal class ChatThreadViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
    private val realtime: RealtimeDispatcher,
) : ViewModel() {
    private val conversationId: String = checkNotNull(savedState[CONVERSATION_ID])
    private val _state = MutableStateFlow<ChatThreadUiState>(ChatThreadUiState.Loading)
    val state = _state.asStateFlow()
    val draft = savedState.getStateFlow(DRAFT, "")
    val title: String = savedState.get<String>(TITLE)?.takeIf { it.isNotBlank() } ?: "Chat"
    private val catchUpLock = Mutex()

    /** Photos shown in the thread, by media id. */
    private val _photos = MutableStateFlow<Map<String, PhotoLoad>>(emptyMap())
    val photos = _photos.asStateFlow()

    /** The JPEG of each photo not uploaded yet, by clientMessageId. Dropped once the server has it. */
    private val photoUploads = mutableMapOf<String, ByteArray>()

    /** Whether the member list was refetched for a sender it did not know yet (at most once per screen). */
    private var namesRefreshed = false

    init { load() }

    fun load() {
        if (_state.value is ChatThreadUiState.Ready) return
        _state.value = ChatThreadUiState.Loading
        viewModelScope.launch {
            val me = when (val result = repository.myUserId()) {
                is ApiResult.Failure -> {
                    _state.value = ChatThreadUiState.Failed(result.error)
                    return@launch
                }
                is ApiResult.Success -> result.value
            }
            showCached(me)
            when (val page = repository.messages(conversationId, null)) {
                is ApiResult.Success -> _state.update { current ->
                    val shown = (current as? ChatThreadUiState.Ready)?.messages.orEmpty()
                    ChatThreadUiState.Ready(conversationId, me, ChatTimeline.merge(shown, page.value.items), page.value.nextCursor)
                }
                // Offline with a cached copy: keep showing it; the next hint or resume catches up.
                is ApiResult.Failure -> _state.update { it as? ChatThreadUiState.Ready ?: ChatThreadUiState.Failed(page.error) }
            }
            loadSenderNames(refresh = false)
        }
    }

    /** Cache first (F21): shows the messages saved on an earlier visit while the newest page loads. */
    private suspend fun showCached(me: String) {
        val cached = repository.cachedMessages(conversationId)
        if (cached.isEmpty()) return
        _state.value = ChatThreadUiState.Ready(conversationId, me, ChatTimeline.merge(emptyList(), cached), olderCursor = null)
    }

    /**
     * Loads the group's member names from the repository cache. Without them the chat shows no sender
     * labels, as in a DM. A failure keeps the names it had.
     */
    private suspend fun loadSenderNames(refresh: Boolean) {
        if (_state.value !is ChatThreadUiState.Ready) return
        val names = (repository.groupMemberNames(conversationId, refresh) as? ApiResult.Success)?.value ?: return
        updateReady { it.copy(senderNames = names) }
        refreshNamesForUnknownSender()
    }

    /** A sender missing from a cached member list may have joined since: refetch the list once. */
    private suspend fun refreshNamesForUnknownSender() {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val names = ready.senderNames ?: return
        if (namesRefreshed) return
        val unknown = ready.messages.any { it.senderId != null && it.senderId != ready.myUserId && it.senderId !in names }
        if (!unknown) return
        namesRefreshed = true
        loadSenderNames(refresh = true)
    }

    fun updateDraft(value: String) { savedState[DRAFT] = value }

    fun send() {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val body = draft.value.trim()
        if (body.isEmpty() || body.length > MAX_BODY) return
        savedState[DRAFT] = ""
        sendPending(ready, ChatContent.Text(body))
    }

    /**
     * Sends a one-off location snapshot (F18) through the same pending and retry path as text.
     * Values outside the contract's ranges are dropped, since the server would reject them with 400.
     * Not wired to the UI yet: the "send my location" flow (W3-T5) calls it.
     */
    fun sendLocation(lat: Double, lon: Double, accuracy: Double, capturedAt: Instant) {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val location = ChatLocation(lat, lon, accuracy, capturedAt)
        if (!location.isValid) return
        sendPending(ready, ChatContent.Location(location))
    }

    /**
     * Sends a photo (F18, W3-B4) through the pending and retry path: upload it first, then send a
     * PHOTO message with the media id. A retry after a failed send reuses the uploaded media id, so
     * the photo is uploaded once. [jpeg] is already downscaled by the screen.
     */
    fun sendPhoto(jpeg: ByteArray) {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        if (jpeg.isEmpty() || jpeg.size > MAX_PHOTO_BYTES) return
        val pending = ChatItem(UUID.randomUUID().toString(), ChatContent.Photo(null), ready.myUserId, DeliveryStatus.Pending)
        photoUploads[pending.clientMessageId] = jpeg
        updateReady { it.copy(messages = it.messages + pending) }
        deliver(ready.conversationId, pending)
    }

    /** Fetches a photo once; a failed fetch is tried again on the next call. */
    fun loadPhoto(mediaId: String) {
        val current = _photos.value[mediaId]
        if (current != null && current != PhotoLoad.Failed) return
        _photos.update { it + (mediaId to PhotoLoad.Loading) }
        viewModelScope.launch {
            val loaded = when (val result = repository.photo(mediaId)) {
                is ApiResult.Success -> PhotoLoad.Loaded(result.value)
                is ApiResult.Failure -> PhotoLoad.Failed
            }
            _photos.update { it + (mediaId to loaded) }
        }
    }

    private fun sendPending(ready: ChatThreadUiState.Ready, content: ChatContent) {
        val pending = ChatItem(UUID.randomUUID().toString(), content, ready.myUserId, DeliveryStatus.Pending)
        updateReady { it.copy(messages = it.messages + pending) }
        deliver(ready.conversationId, pending)
    }

    /** Sends a failed message again with the same clientMessageId, so the server stores it at most once. */
    fun retry(clientMessageId: String) {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val failed = ready.messages.firstOrNull {
            it.clientMessageId == clientMessageId && it.status == DeliveryStatus.Failed
        } ?: return
        setStatus(clientMessageId, DeliveryStatus.Pending)
        deliver(ready.conversationId, failed)
    }

    fun loadOlder() {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val cursor = ready.olderCursor ?: return
        if (ready.loadingOlder) return
        updateReady { it.copy(loadingOlder = true, olderFailed = false) }
        viewModelScope.launch {
            when (val page = repository.messages(ready.conversationId, cursor)) {
                is ApiResult.Success -> updateReady {
                    it.copy(
                        messages = ChatTimeline.merge(it.messages, page.value.items),
                        olderCursor = page.value.nextCursor,
                        loadingOlder = false,
                    )
                }
                is ApiResult.Failure -> updateReady { it.copy(loadingOlder = false, olderFailed = true) }
            }
            refreshNamesForUnknownSender()
        }
    }

    /** Catches up with the messages changes route (see [catchUp]). */
    fun refresh() {
        viewModelScope.launch { catchUpAndName() }
    }

    /**
     * Refetches on realtime hints for this conversation and after a reconnect or resume.
     * The screen calls this only while it is visible; cancelling the caller stops listening.
     */
    suspend fun followRealtime() {
        realtime.messages
            .filter { it !is Refetch.Changed || it.hint.conversationId == conversationId }
            .conflate()
            .collect { refetch ->
                when (val current = _state.value) {
                    ChatThreadUiState.Loading -> Unit
                    is ChatThreadUiState.Failed -> load()
                    is ChatThreadUiState.Ready -> {
                        val shown = refetch is Refetch.Changed && current.messages.any { it.serverId == refetch.hint.messageId }
                        if (!shown) catchUpAndName()
                    }
                }
            }
    }

    private suspend fun catchUpAndName() {
        catchUp()
        refreshNamesForUnknownSender()
    }

    /**
     * Reads `messages/changes` from the saved sync cursor while `hasMore`. With a cursor, each page is applied
     * as it arrives (upserts merged, tombstones removed) and saved with its cursor in one transaction
     * of the offline cache. Without one,
     * the pages form a snapshot of every live message, which replaces the rows stored before it
     * started once complete (so a message deleted before it is dropped too) and leaves nothing older
     * to load. Local pending/failed rows and rows confirmed while it was in flight are kept.
     * `SYNC_CURSOR_INVALID` drops the cursor and reloads the first page; any other failure changes
     * nothing, and the next hint or resume tries again from the same cursor.
     */
    private suspend fun catchUp() = catchUpLock.withLock {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return@withLock
        // Stored rows from before a snapshot that it does not list were deleted. Rows stored while
        // it was in flight (this device's own sends) are newer than it and must stay.
        val storedBefore = ready.messages.mapNotNullTo(HashSet()) { it.serverId }
        var since = repository.syncCursor(conversationId)
        val snapshot = if (since == null) LinkedHashMap<String, MessageResponse>() else null
        do {
            val page = when (val result = repository.messageChanges(conversationId, since)) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> {
                    if (result.error.isSyncCursorInvalid) reloadFirstPage()
                    return@withLock
                }
            }
            val gone = page.tombstones.mapTo(HashSet()) { it.id }
            if (snapshot != null) {
                page.changes.forEach { snapshot[it.id] = it }
                snapshot.keys.removeAll(gone)
            } else {
                repository.saveSyncPage(conversationId, page.changes, gone, page.nextCursor)
                updateReady { it.copy(messages = ChatTimeline.merge(ChatTimeline.remove(it.messages, gone), page.changes)) }
            }
            since = page.nextCursor
        } while (page.hasMore)
        if (snapshot != null) {
            repository.saveSyncPage(conversationId, snapshot.values.toList(), storedBefore - snapshot.keys, checkNotNull(since))
            updateReady {
                val kept = it.messages.filter { item -> item.serverId == null || item.serverId !in storedBefore }
                it.copy(messages = ChatTimeline.merge(kept, snapshot.values.toList()), olderCursor = null)
            }
        }
    }

    /** After `SYNC_CURSOR_INVALID`: forget the cursor and start again from the newest history page. */
    private suspend fun reloadFirstPage() {
        repository.dropSyncCursor(conversationId)
        val page = (repository.messages(conversationId, null) as? ApiResult.Success)?.value ?: return
        updateReady {
            val local = it.messages.filter { item -> item.serverId == null }
            it.copy(messages = ChatTimeline.merge(local, page.items), olderCursor = page.nextCursor, olderFailed = false)
        }
    }

    private fun deliver(conversationId: String, item: ChatItem) {
        viewModelScope.launch {
            val result = when (val content = item.content) {
                is ChatContent.Text -> repository.send(conversationId, item.clientMessageId, content.body)
                is ChatContent.Location -> repository.sendLocation(conversationId, item.clientMessageId, content.location)
                is ChatContent.Photo -> deliverPhoto(conversationId, item.clientMessageId, content)
                // Never written by this app, so never pending.
                ChatContent.Unsupported -> return@launch
            }
            when (result) {
                is ApiResult.Success -> updateReady { it.copy(messages = ChatTimeline.merge(it.messages, listOf(result.value))) }
                is ApiResult.Failure -> setStatus(item.clientMessageId, DeliveryStatus.Failed)
            }
        }
    }

    private suspend fun deliverPhoto(conversationId: String, clientMessageId: String, content: ChatContent.Photo): ApiResult<MessageResponse> {
        val mediaId = content.mediaId ?: run {
            val jpeg = photoUploads[clientMessageId] ?: return ApiResult.Failure(ApiError.Storage)
            when (val uploaded = repository.uploadPhoto(conversationId, jpeg)) {
                is ApiResult.Failure -> return uploaded
                is ApiResult.Success -> uploaded.value
            }
        }
        if (content.mediaId == null) {
            photoUploads.remove(clientMessageId)
            updateReady { ready ->
                ready.copy(
                    messages = ready.messages.map {
                        if (it.serverId == null && it.clientMessageId == clientMessageId) it.copy(content = ChatContent.Photo(mediaId)) else it
                    },
                )
            }
        }
        return repository.sendPhoto(conversationId, clientMessageId, mediaId)
    }

    private fun setStatus(clientMessageId: String, status: DeliveryStatus) = updateReady { ready ->
        ready.copy(
            messages = ready.messages.map {
                if (it.serverId == null && it.clientMessageId == clientMessageId) it.copy(status = status) else it
            },
        )
    }

    private fun updateReady(transform: (ChatThreadUiState.Ready) -> ChatThreadUiState.Ready) {
        _state.update { if (it is ChatThreadUiState.Ready) transform(it) else it }
    }

    companion object {
        /** Server limit from SendMessageDto (MaxLength counts UTF-16 units, like String.length). */
        const val MAX_BODY = 4000
        /** Server cap on an upload (W2-T2). */
        const val MAX_PHOTO_BYTES = 10 * 1024 * 1024
        /** Nav argument shared by the group chat and DM threads. */
        const val CONVERSATION_ID = "conversationId"
        const val TITLE = "title"
        private const val DRAFT = "draft"
    }
}
