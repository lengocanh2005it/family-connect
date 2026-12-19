package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LOCATION
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.chat.PHOTO
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.drafts.DraftStore
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.OutboxMessage
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.core.outbox.isRetryable
import com.familyconnect.app.core.network.valueOr
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Same limit as `MESSAGE_BODY_MAX_LENGTH` in the API's send-message DTO. */
internal const val MESSAGE_MAX_LENGTH = 4000

internal sealed interface ChatUiState {
    data object Loading : ChatUiState
    /** [canRetry] is false when retrying cannot help, such as a peer who left the Family. */
    data class Error(val message: String, val canRetry: Boolean = true) : ChatUiState
    data class Content(
        val messages: List<ChatMessage>,
        val canLoadMore: Boolean,
        val loadingOlder: Boolean = false,
        val members: MemberNames = MemberNames.Unavailable,
        /** A direct conversation names no senders: the only other one is in the title. */
        val isDirect: Boolean = false,
        val capturingSnapshot: Boolean = false,
        val sendingPhoto: Boolean = false,
        val mapSnapshot: LocationSnapshotDto? = null,
    ) : ChatUiState {
        /** Group chats name senders next to an avatar column; a DM has one other sender, in the title. */
        val showsSenders: Boolean get() = !isDirect

        /** The sender to show above [messages][index]: only on the first message of someone else's run. */
        fun senderAt(index: Int): Sender? =
            if (showsSenders && startsSenderRun(messages, index)) members.senderOf(messages[index].senderId) else null
    }
}

/** A one-off message for a toast; [retry] repeats the request that failed. */
internal data class ChatNotice(val text: String, val retry: (() -> Unit)? = null)

private data class OpenConversation(val id: String, val myUserId: String)

/** What get-or-create says about the DM held: still it, a new one, none for now, or no answer. */
private enum class Reopen { SAME, MOVED, CLOSED, UNREACHABLE }

/**
 * The family group chat (F16), or a direct conversation with [peerUserId] (F17) when the route
 * names one. Server time and id decide the order, never the phone clock.
 */
@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
    private val families: FamilyRepository,
    private val outbox: MessageOutbox,
    private val hints: RealtimeHints,
    private val fixes: LocationFixSource,
    private val drafts: DraftStore,
    private val uploads: MomentUploadRepository,
    private val encoder: UploadPhotoEncoder,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState["familyId"])
    private val peerUserId: String? = savedState["peer"]
    val title: String = savedState["name"] ?: "Family chat"
    val draft = savedState.getStateFlow("draft", "")
    private val draftEpoch = drafts.epoch()
    private var hasCurrentDraft = false

    private val _state = MutableStateFlow<ChatUiState>(ChatUiState.Loading)
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val events = Channel<ChatNotice>(Channel.BUFFERED)
    val notices: Flow<ChatNotice> = events.receiveAsFlow()

    private var openConversation: OpenConversation? = null
    private var members: MemberNames = MemberNames.Unavailable
    private var membersJob: Job? = null
    private var olderCursor: String? = null
    private var outboxJob: Job? = null
    private var watchedConversationId: String? = null
    private var refreshJob: Job? = null
    private var outboxItems = emptyList<OutboxMessage>()
    private var observedOutboxIds = emptySet<String>()
    private val sentIds = HashSet<String>()
    private var visible = false
    /** What the server was last told is read: the open conversation and its newest message from someone else. */
    private var readUpTo: Pair<String, String?>? = null

    init {
        load()
        loadMembersIfNeeded()
        refetchOnHints()
    }

    /** A hint says only that something changed; the newest page is fetched over REST (realtime contract). */
    private fun refetchOnHints() = viewModelScope.launch {
        hints.events.collect { event ->
            val forThisChat = event is RealtimeEvent.MessageCreated && event.conversationId == openConversation?.id
            if (forThisChat || event == RealtimeEvent.Resync) refresh()
        }
    }

    /**
     * Names are a nicety: a failure keeps the chat usable, and [retry] or [refresh] fetch again
     * while the list is missing or a shown sender is not in it (someone who joined since).
     */
    private fun loadMembersIfNeeded() {
        if (peerUserId != null || membersJob?.isActive == true) return
        val known = members
        val shown = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
        if (known is MemberNames.Loaded && shown.all { it.isMine || it.senderId in known.byUserId }) return
        membersJob = viewModelScope.launch {
            val result = families.members(familyId)
            if (result !is ApiResult.Success) return@launch
            members = MemberNames.Loaded(result.value.associate { it.userId to it.displayName })
            _state.update { if (it is ChatUiState.Content) it.copy(members = members) else it }
        }
    }

    /** The screen is in front ([visible]) or not; only a chat the user can see counts as read. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        markReadIfNeeded()
    }

    /**
     * Tells the server the chat is read (F19) so its inbox row closes: once when the chat is
     * first on screen, then for each newer message from someone else. A failure is silent: the
     * next successful fetch or return to the screen tries again, and the inbox can still be
     * marked read by hand.
     */
    private fun markReadIfNeeded() {
        if (!visible) return
        val conversation = openConversation ?: return
        val shown = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
        val newest = shown.lastOrNull { it.id != null && !it.isMine }?.id
        val target = conversation.id to newest
        if (readUpTo == target) return
        readUpTo = target
        viewModelScope.launch {
            if (repository.markRead(conversation.id) is ApiResult.Failure && readUpTo == target) readUpTo = null
        }
    }

    fun updateDraft(value: String) {
        hasCurrentDraft = true
        savedState["draft"] = value
        openConversation?.let { drafts.saveMessageDraft(draftEpoch, familyId, it.id, value) }
    }

    private suspend fun restoreDraft(conversation: OpenConversation) {
        if (!hasCurrentDraft) {
            val saved = drafts.messageDraft(draftEpoch, conversation.id)
            if (!hasCurrentDraft) savedState["draft"] = saved.orEmpty().take(MESSAGE_MAX_LENGTH)
        }
        hasCurrentDraft = true
        drafts.saveMessageDraft(draftEpoch, familyId, conversation.id, draft.value)
    }

    fun retry() {
        _state.value = ChatUiState.Loading
        load()
        loadMembersIfNeeded()
    }

    private fun load() = viewModelScope.launch {
        // A DM is asked for again on every load: the one held may have been archived meanwhile.
        val conversation = openConversation?.takeIf { peerUserId == null } ?: run {
            val me = repository.myUserId().valueOr { return@launch fail(it) }
            val id = if (peerUserId == null) {
                repository.groupConversation(familyId).valueOr { return@launch fail(it) }.id
            } else {
                repository.directConversation(familyId, peerUserId).valueOr { return@launch failDirect(it) }.id
            }
            OpenConversation(id, me).also {
                openConversation = it
                restoreDraft(it)
            }
        }
        show(conversation, repository.messages(conversation.id, cursor = null).valueOr { return@launch fail(it) })
    }

    private fun show(conversation: OpenConversation, page: MessagePageDto) {
        olderCursor = page.nextCursor
        _state.value = ChatUiState.Content(
            page.items.toModels(conversation),
            page.nextCursor != null,
            members = members,
            isDirect = peerUserId != null,
        )
        watchOutbox(conversation)
        showOutbox(conversation, outboxItems)
        markReadIfNeeded()
    }

    private fun watchOutbox(conversation: OpenConversation) {
        if (watchedConversationId == conversation.id) return
        // A DM that moved to a new conversation has its own outbox; the old one's items stay behind.
        outboxJob?.cancel()
        watchedConversationId = conversation.id
        outboxItems = emptyList()
        observedOutboxIds = emptySet()
        outboxJob = viewModelScope.launch {
            outbox.messages(conversation.id).collect { items ->
                val sentIdsBefore = outboxItems.filter { it.state == OutboxState.SENT }.mapTo(HashSet()) { it.clientMessageId }
                val newlySent = items.any { it.state == OutboxState.SENT && it.clientMessageId !in sentIdsBefore }
                outboxItems = items
                showOutbox(conversation, items)
                if (newlySent) refreshMessages(conversation)
            }
        }
    }

    private fun showOutbox(conversation: OpenConversation, items: List<OutboxMessage>) {
        val ids = items.mapTo(HashSet()) { it.clientMessageId }
        _state.update { current ->
            if (current !is ChatUiState.Content) return@update current
            val retained = current.messages.filterNot {
                it.id == null && it.clientMessageId in observedOutboxIds && it.clientMessageId !in ids
            }
            val pendingIds = retained.filter { it.id == null }.mapTo(HashSet()) { it.clientMessageId }
            val newest = retained.mapNotNull { it.createdAt }.maxOrNull()
            val delivered = items.mapNotNull { it.sentMessage }.filter {
                it.clientMessageId in pendingIds || newest == null || !Instant.parse(it.createdAt).isBefore(newest)
            }
            val shownIds = retained.mapNotNullTo(HashSet()) { it.id }
            sentIds += delivered.filter { it.id !in shownIds }.map { it.id }
            current.copy(messages = mergeMessages(retained,
                items.filter { it.state != OutboxState.SENT }.map { it.toModel(conversation.myUserId) } +
                    delivered.map { it.toModel(conversation.myUserId) },
            ))
        }
        observedOutboxIds = ids
    }

    /**
     * A leave or remove archives the pair's DM. Get-or-create then answers with their current
     * conversation, new and empty after a rejoin, which replaces the held one here; or with 404
     * ([Reopen.CLOSED]) while the two are not both Family Members. Messages not yet sent stay on
     * screen as failed, under new ids, so a tap sends them to the new conversation; the outbox
     * drops the old ones for the archived conversation at its first 404 there.
     * [resending] is the one the caller delivers again itself.
     */
    private suspend fun reopenDirect(held: OpenConversation, resending: String? = null): Reopen {
        if (peerUserId == null) return Reopen.SAME
        val current = repository.directConversation(familyId, peerUserId)
            .valueOr { return if (it.isNotFound) Reopen.CLOSED else Reopen.UNREACHABLE }
        if (current.id == held.id) return Reopen.SAME
        val moved = held.copy(id = current.id)
        val page = repository.messages(moved.id, cursor = null).valueOr { return Reopen.UNREACHABLE }
        val unsent = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
            .filter { it.id == null && it.clientMessageId != resending }
            .map { it.copy(clientMessageId = UUID.randomUUID().toString(), status = MessageStatus.FAILED, failureReason = null) }
        openConversation = moved
        restoreDraft(moved)
        show(moved, page)
        mergeIntoContent(unsent)
        return Reopen.MOVED
    }

    fun refresh() {
        loadMembersIfNeeded()
        val conversation = openConversation ?: return
        if (peerUserId == null) return refreshMessages(conversation)
        viewModelScope.launch {
            // The member who stayed can still read an archived DM, so only asking finds the new one.
            if (reopenDirect(conversation) != Reopen.MOVED) refreshMessages(conversation)
        }
    }

    /** Fetches the newest page; a newer call replaces one still running. */
    private fun refreshMessages(conversation: OpenConversation) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val page = repository.messages(conversation.id, cursor = null, refresh = true)
                .valueOr { return@launch readFailed(conversation, it, retry = ::refresh) }
            val incoming = page.items.toModels(conversation)
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val shownIds = current.messages.mapNotNullTo(HashSet()) { it.id }
                val oldest = page.items.lastOrNull()?.id
                val hasGap = page.nextCursor != null && shownIds.isNotEmpty() && oldest != null &&
                    (oldest !in shownIds || oldest in sentIds)
                if (!hasGap) return@update current.copy(messages = mergeMessages(current.messages, incoming))
                olderCursor = page.nextCursor
                val unsent = current.messages.filter { it.id == null }
                current.copy(messages = mergeMessages(unsent, incoming), canLoadMore = true)
            }
            // A sender seen for the first time in this page may have joined since the last fetch.
            loadMembersIfNeeded()
            // A fetch that outlived a DM's move to a new conversation says nothing about the new one.
            if (conversation.id == openConversation?.id) markReadIfNeeded()
        }
    }

    fun loadOlder() {
        val conversation = openConversation ?: return
        val cursor = olderCursor ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.loadingOlder) return
        _state.value = content.copy(loadingOlder = true)
        viewModelScope.launch {
            val result = repository.messages(conversation.id, cursor)
            if (result is ApiResult.Success) olderCursor = result.value.nextCursor
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val merged = (result as? ApiResult.Success)?.let { mergeMessages(current.messages, it.value.items.toModels(conversation)) }
                current.copy(messages = merged ?: current.messages, canLoadMore = olderCursor != null, loadingOlder = false)
            }
            if (result is ApiResult.Failure) readFailed(conversation, result.error, retry = ::loadOlder)
        }
    }

    fun send() {
        val text = draft.value.trim()
        if (text.isEmpty() || _state.value !is ChatUiState.Content) return
        if (text.length > MESSAGE_MAX_LENGTH) {
            events.trySend(ChatNotice("Messages can be up to $MESSAGE_MAX_LENGTH characters."))
            return
        }
        updateDraft("")
        deliver(UUID.randomUUID().toString(), text)
    }

    fun openSnapshot(clientMessageId: String) {
        val content = _state.value as? ChatUiState.Content ?: return
        val location = content.messages.firstOrNull { it.clientMessageId == clientMessageId }?.location ?: return
        _state.value = content.copy(mapSnapshot = location)
    }

    /**
     * Picks a photo (a content URI from the Photo Picker), re-encodes it to a
     * bounded JPEG, uploads it once, then queues the PHOTO message with the
     * returned media id. A retry of the message reuses the stored id.
     */
    fun sendPhoto(uri: String) {
        val conversation = openConversation ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.sendingPhoto) return
        _state.value = content.copy(sendingPhoto = true)
        viewModelScope.launch {
            try {
                // The encoder already switches to IO for the decode and compress.
                val jpeg = encoder.encode(uri)
                when (val uploaded = uploads.uploadPhoto(familyId, jpeg) { }) {
                    is ApiResult.Success -> {
                        val id = UUID.randomUUID().toString()
                        mergeIntoContent(
                            listOf(
                                unsent(id, "📷 Photo", MessageStatus.PENDING, conversation.myUserId)
                                    .copy(mediaId = uploaded.value.id)
                            )
                        )
                        when (val outcome = outbox.sendPhoto(familyId, conversation.id, id, uploaded.value.id)) {
                            is SendOutcome.Sent -> {
                                sentIds += outcome.message.id
                                mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                            }
                            SendOutcome.Queued, SendOutcome.Failed -> Unit
                            is SendOutcome.Rejected -> handlePhotoRejected(id, uploaded.value.id, outcome.error)
                        }
                    }
                    is ApiResult.Failure -> notify(uploaded.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                events.trySend(ChatNotice("Couldn't read that photo. Pick another one."))
            } finally {
                _state.update { if (it is ChatUiState.Content) it.copy(sendingPhoto = false) else it }
            }
        }
    }

    fun closeSnapshot() {
        val content = _state.value as? ChatUiState.Content ?: return
        _state.value = content.copy(mapSnapshot = null)
    }

    fun sendSnapshot(precise: Boolean?) {
        val conversation = openConversation ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.isDirect || content.capturingSnapshot) return
        if (precise == null) {
            showLocationPermissionNotice()
            return
        }
        _state.value = content.copy(capturingSnapshot = true)
        viewModelScope.launch {
            val fix = try {
                withTimeoutOrNull(8_000) { fixes.current(precise) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                showLocationPermissionNotice()
                return@launch
            } catch (_: Exception) {
                null
            } finally {
                _state.update { if (it is ChatUiState.Content) it.copy(capturingSnapshot = false) else it }
            }
            val accuracy = fix?.accuracyMeters?.toDouble()
            val capturedAt = fix?.capturedAt
            if (fix == null || capturedAt == null || fix.latitude !in -90.0..90.0 || fix.longitude !in -180.0..180.0 ||
                accuracy == null || !accuracy.isFinite() || accuracy < 0
            ) {
                events.trySend(ChatNotice("Couldn't get your location. Turn on Location and try again."))
                return@launch
            }
            val id = UUID.randomUUID().toString()
            val snapshot = LocationSnapshotDto(fix.latitude, fix.longitude, accuracy, capturedAt.toString())
            deliverSnapshot(conversation, unsent(id, "Shared a location", MessageStatus.PENDING, conversation.myUserId).copy(location = snapshot))
        }
    }

    private fun showLocationPermissionNotice() {
        events.trySend(ChatNotice("Allow location permission in Settings to share your current location."))
    }

    private fun deliverSnapshot(conversation: OpenConversation, message: ChatMessage) {
        val snapshot = requireNotNull(message.location)
        mergeIntoContent(listOf(message.copy(status = MessageStatus.PENDING)))
        viewModelScope.launch {
            when (val result = repository.sendSnapshot(conversation.id, message.clientMessageId, snapshot)) {
                is ApiResult.Success -> {
                    sentIds += result.value.id
                    mergeIntoContent(listOf(result.value.toModel(conversation.myUserId)))
                }
                is ApiResult.Failure -> {
                    if (result.error.isRetryable) {
                        mergeIntoContent(listOf(message.copy(status = MessageStatus.FAILED)))
                    } else {
                        _state.update { current ->
                            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                                it.id == null && it.clientMessageId == message.clientMessageId
                            }) else current
                        }
                        notify(result.error)
                    }
                }
            }
        }
    }

    /** Resends a failed message with the same clientMessageId, so the server stores it once. */
    fun retrySend(clientMessageId: String) {
        val content = _state.value as? ChatUiState.Content ?: return
        val failed = content.messages.firstOrNull { it.clientMessageId == clientMessageId && it.status == MessageStatus.FAILED } ?: return
        val conversation = openConversation ?: return
        if (failed.isHelp) {
            val request = outboxItems.firstOrNull { it.clientMessageId == clientMessageId && it.isHelp } ?: return
            mergeIntoContent(listOf(failed.copy(status = MessageStatus.PENDING)))
            viewModelScope.launch {
                when (val outcome = outbox.sendHelp(familyId, conversation.id, clientMessageId, request.body, request.location)) {
                    is SendOutcome.Sent -> {
                        sentIds += outcome.message.id
                        mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                    }
                    SendOutcome.Queued, SendOutcome.Failed -> Unit
                    is SendOutcome.Rejected -> {
                        _state.update { current ->
                            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                                it.id == null && it.clientMessageId == clientMessageId
                            }) else current
                        }
                        notify(outcome.error)
                    }
                }
            }
        }
        else if (failed.location != null) deliverSnapshot(conversation, failed)
        else if (failed.mediaId != null) deliverPhoto(failed.clientMessageId, failed.mediaId)
        else deliver(failed.clientMessageId, failed.text)
    }

    /** Sends a PHOTO message whose media is uploaded already: a retry never uploads again. */
    private fun deliverPhoto(clientMessageId: String, mediaId: String) {
        val conversation = openConversation ?: return
        mergeIntoContent(listOf(unsent(clientMessageId, "📷 Photo", MessageStatus.PENDING, conversation.myUserId).copy(mediaId = mediaId)))
        viewModelScope.launch {
            when (val outcome = outbox.sendPhoto(familyId, conversation.id, clientMessageId, mediaId)) {
                is SendOutcome.Sent -> {
                    sentIds += outcome.message.id
                    mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                }
                SendOutcome.Queued, SendOutcome.Failed -> Unit
                is SendOutcome.Rejected -> handlePhotoRejected(clientMessageId, mediaId, outcome.error)
            }
        }
    }

    /** Like a text send, a refused photo reopens an archived DM before it is dropped. */
    private suspend fun handlePhotoRejected(clientMessageId: String, mediaId: String, error: ApiError) {
        val conversation = openConversation ?: return
        val reopen = if (error.isNotFound) reopenDirect(conversation, resending = clientMessageId) else Reopen.SAME
        if (reopen == Reopen.MOVED) return deliverPhoto(clientMessageId, mediaId)
        if (reopen == Reopen.UNREACHABLE) {
            return mergeIntoContent(listOf(unsent(clientMessageId, "📷 Photo", MessageStatus.FAILED, conversation.myUserId).copy(mediaId = mediaId)))
        }
        _state.update { current ->
            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                it.id == null && it.clientMessageId == clientMessageId
            }) else current
        }
        if (reopen == Reopen.CLOSED) events.trySend(ChatNotice(closedDirectMessage)) else notify(error)
    }

    private fun deliver(clientMessageId: String, text: String) {
        val conversation = openConversation ?: return
        mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.PENDING, conversation.myUserId)))
        viewModelScope.launch {
            when (val outcome = outbox.send(familyId, conversation.id, clientMessageId, text)) {
                is SendOutcome.Sent -> {
                    sentIds += outcome.message.id
                    mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                }
                SendOutcome.Queued, SendOutcome.Failed -> Unit
                is SendOutcome.Rejected -> {
                    // The server will never accept this message here (removed from the family, invalid
                    // body, id reused), so retrying is pointless: drop the bubble and say why, unless
                    // the pair has a new conversation to send it to.
                    val reopen = if (outcome.error.isNotFound) reopenDirect(conversation, resending = clientMessageId) else Reopen.SAME
                    if (reopen == Reopen.MOVED) return@launch deliver(clientMessageId, text)
                    if (reopen == Reopen.UNREACHABLE) {
                        // The outbox dropped the rejected message; a tap queues it again.
                        return@launch mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.FAILED, conversation.myUserId)))
                    }
                    _state.update { current ->
                        if (current is ChatUiState.Content) {
                            current.copy(messages = current.messages.filterNot { it.id == null && it.clientMessageId == clientMessageId })
                        } else current
                    }
                    if (reopen == Reopen.CLOSED) events.trySend(ChatNotice(closedDirectMessage)) else notify(outcome.error)
                }
            }
        }
    }

    private fun mergeIntoContent(incoming: List<ChatMessage>) = _state.update { current ->
        if (current is ChatUiState.Content) current.copy(messages = mergeMessages(current.messages, incoming)) else current
    }

    private fun fail(error: ApiError) {
        _state.value = ChatUiState.Error(chatErrorMessage(error))
    }

    /** A read of an archived DM moves to the pair's new conversation, or closes the thread when there is none. */
    private suspend fun readFailed(conversation: OpenConversation, error: ApiError, retry: () -> Unit) {
        when (if (error.isNotFound) reopenDirect(conversation) else Reopen.SAME) {
            Reopen.MOVED -> Unit
            Reopen.CLOSED -> _state.value = ChatUiState.Error(closedDirectMessage, canRetry = false)
            Reopen.SAME, Reopen.UNREACHABLE -> notify(error, retry)
        }
    }

    /** Either of the pair may be the one who left, so the wording names neither as gone. */
    private val closedDirectMessage get() = "You and $title are no longer in the same family, so you can't message each other."

    /** A 404 while opening a DM means one of the pair is no longer an active Family Member. */
    private fun failDirect(error: ApiError) {
        _state.value = if (error.isNotFound) {
            ChatUiState.Error(closedDirectMessage, canRetry = false)
        } else {
            ChatUiState.Error(chatErrorMessage(error))
        }
    }

    private fun notify(error: ApiError, retry: (() -> Unit)? = null) {
        events.trySend(ChatNotice(chatErrorMessage(error), retry))
    }
}

private fun unsent(clientMessageId: String, text: String, status: MessageStatus, myUserId: String) =
    ChatMessage(id = null, clientMessageId = clientMessageId, text = text, isMine = true, createdAt = null, status = status, senderId = myUserId)

private fun List<MessageDto>.toModels(conversation: OpenConversation) =
    mergeMessages(emptyList(), map { it.toModel(conversation.myUserId) })

/** TEXT and HELP show their body; the bubble marks a request for help. Other types get a line, never an empty bubble, until the app shows them. */
private fun MessageDto.displayText(): String = when (type) {
    "TEXT", "HELP" -> body.orEmpty()
    LOCATION -> "📍 Shared a location"
    PHOTO -> "📷 Photo"
    else -> "This message needs a newer version of the app."
}

private fun MessageDto.toModel(myUserId: String) = ChatMessage(
    id = id,
    clientMessageId = clientMessageId,
    text = displayText(),
    isMine = senderId == myUserId,
    createdAt = Instant.parse(createdAt),
    status = MessageStatus.SENT,
    senderId = senderId,
    location = location.takeIf { type == LOCATION || type == "HELP" },
    mediaId = mediaId.takeIf { type == PHOTO },
    isHelp = type == "HELP",
)

private fun OutboxMessage.toModel(myUserId: String) = unsent(
    clientMessageId,
    body,
    when (state) {
        OutboxState.QUEUED -> MessageStatus.QUEUED
        OutboxState.FAILED -> MessageStatus.FAILED
        else -> MessageStatus.PENDING
    },
    myUserId,
).copy(failureReason = failureReason, mediaId = mediaId, location = location, isHelp = isHelp)

private val ApiError.isNotFound: Boolean get() = (this as? ApiError.Unexpected)?.status == 404

internal fun chatErrorMessage(error: ApiError): String = when {
    error == ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
    error == ApiError.Unauthorized -> "Your session has expired. Sign in again."
    error is ApiError.Validation -> error.message ?: "This message can't be sent."
    (error as? ApiError.Unexpected)?.status == 404 -> "This chat is not available. You may no longer be in this family."
    (error as? ApiError.Unexpected)?.code == "CLIENT_MESSAGE_ID_REUSED" -> "This message conflicts with one already sent."
    else -> "Something went wrong. Please try again."
}
