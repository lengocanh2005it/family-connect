package com.familyconnect.app.ui.chat.thread

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.RealtimeDispatcher
import com.familyconnect.app.core.realtime.Refetch
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.repository.chatrepository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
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
    ) : ChatThreadUiState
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

    init { load() }

    fun load() {
        if (_state.value is ChatThreadUiState.Ready) return
        _state.value = ChatThreadUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = loadNewest()) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> ChatThreadUiState.Failed(result.error)
            }
        }
    }

    fun updateDraft(value: String) { savedState[DRAFT] = value }

    fun send() {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return
        val body = draft.value.trim()
        if (body.isEmpty() || body.length > MAX_BODY) return
        val pending = ChatItem(UUID.randomUUID().toString(), body, ready.myUserId, DeliveryStatus.Pending)
        savedState[DRAFT] = ""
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
        }
    }

    /** Fetches the messages newer than the timeline and merges them. Keeps the older-page cursor. */
    fun refresh() {
        viewModelScope.launch { catchUp() }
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
                        if (!shown) catchUp()
                    }
                }
            }
    }

    /**
     * There is no "newer than" cursor, so read pages newest first until one overlaps the timeline.
     * If none does within [MAX_CATCH_UP_PAGES], restart the timeline from what was read, so scrolling
     * up continues from there and no message is skipped. A failure changes nothing: the next hint or
     * resume tries again.
     */
    private suspend fun catchUp() = catchUpLock.withLock {
        val ready = _state.value as? ChatThreadUiState.Ready ?: return@withLock
        val shown = ready.messages.mapNotNullTo(HashSet()) { it.serverId }
        val fetched = mutableListOf<MessageResponse>()
        var cursor: String? = null
        // With no stored message there is nothing to overlap, so the newest page is enough.
        val maxPages = if (shown.isEmpty()) 1 else MAX_CATCH_UP_PAGES
        repeat(maxPages) {
            val page = (repository.messages(conversationId, cursor) as? ApiResult.Success)?.value ?: return@withLock
            fetched += page.items
            if (page.nextCursor == null || page.items.any { it.id in shown }) {
                updateReady { it.copy(messages = ChatTimeline.merge(it.messages, fetched)) }
                return@withLock
            }
            cursor = page.nextCursor
        }
        updateReady {
            it.copy(messages = ChatTimeline.merge(it.messages.filter { item -> item.serverId == null }, fetched), olderCursor = cursor)
        }
    }

    private suspend fun loadNewest(): ApiResult<ChatThreadUiState.Ready> {
        val me = when (val result = repository.myUserId()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        return when (val page = repository.messages(conversationId, null)) {
            is ApiResult.Failure -> page
            is ApiResult.Success -> ApiResult.Success(
                ChatThreadUiState.Ready(
                    conversationId = conversationId,
                    myUserId = me,
                    messages = ChatTimeline.merge(emptyList(), page.value.items),
                    olderCursor = page.value.nextCursor,
                ),
            )
        }
    }

    private fun deliver(conversationId: String, item: ChatItem) {
        viewModelScope.launch {
            when (val result = repository.send(conversationId, item.clientMessageId, item.body.orEmpty())) {
                is ApiResult.Success -> updateReady { it.copy(messages = ChatTimeline.merge(it.messages, listOf(result.value))) }
                is ApiResult.Failure -> setStatus(item.clientMessageId, DeliveryStatus.Failed)
            }
        }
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
        /** How many pages a catch-up reads before it gives up bridging the gap. */
        const val MAX_CATCH_UP_PAGES = 5
        /** Nav argument shared by the group chat and DM threads. */
        const val CONVERSATION_ID = "conversationId"
        const val TITLE = "title"
        private const val DRAFT = "draft"
    }
}
