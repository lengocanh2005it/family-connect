package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Same limit as `MESSAGE_BODY_MAX_LENGTH` in the API's send-message DTO. */
internal const val MESSAGE_MAX_LENGTH = 4000

internal sealed interface ChatUiState {
    data object Loading : ChatUiState
    data class Error(val message: String) : ChatUiState
    data class Content(
        val messages: List<ChatMessage>,
        val canLoadMore: Boolean,
        val loadingOlder: Boolean = false,
        val members: MemberNames = MemberNames.Unavailable,
    ) : ChatUiState {
        /** The sender to show above [messages][index]: only on the first message of someone else's run. */
        fun senderAt(index: Int): Sender? =
            if (startsSenderRun(messages, index)) members.senderOf(messages[index].senderId) else null
    }
}

/** A one-off message for a toast; [retry] repeats the request that failed. */
internal data class ChatNotice(val text: String, val retry: (() -> Unit)? = null)

private data class OpenConversation(val id: String, val myUserId: String)

/** The family group chat (F16). Server time and id decide the order, never the phone clock. */
@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
    private val families: FamilyRepository,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState["familyId"])
    val title: String = savedState["name"] ?: "Family chat"
    val draft = savedState.getStateFlow("draft", "")

    private val _state = MutableStateFlow<ChatUiState>(ChatUiState.Loading)
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val events = Channel<ChatNotice>(Channel.BUFFERED)
    val notices: Flow<ChatNotice> = events.receiveAsFlow()

    private var openConversation: OpenConversation? = null
    private var members: MemberNames = MemberNames.Unavailable
    private var membersJob: Job? = null
    private var olderCursor: String? = null

    init {
        load()
        loadMembersIfNeeded()
    }

    /**
     * Names are a nicety: a failure keeps the chat usable, and [retry] or [refresh] fetch again
     * while the list is missing or a shown sender is not in it (someone who joined since).
     */
    private fun loadMembersIfNeeded() {
        if (membersJob?.isActive == true) return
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

    fun updateDraft(value: String) {
        savedState["draft"] = value
    }

    fun retry() {
        _state.value = ChatUiState.Loading
        load()
        loadMembersIfNeeded()
    }

    private fun load() = viewModelScope.launch {
        val conversation = openConversation ?: run {
            val me = repository.myUserId().valueOr { return@launch fail(it) }
            val group = repository.groupConversation(familyId).valueOr { return@launch fail(it) }
            OpenConversation(group.id, me).also { openConversation = it }
        }
        val page = repository.messages(conversation.id, cursor = null).valueOr { return@launch fail(it) }
        olderCursor = page.nextCursor
        _state.value = ChatUiState.Content(page.items.toModels(conversation), page.nextCursor != null, members = members)
    }

    /**
     * Fetches the newest page and merges it in. Called when the screen resumes. When the page
     * shares no message with the list, more than a page arrived meanwhile, so the history
     * restarts from this page instead of keeping a hole that "load older" would never fill.
     */
    fun refresh() {
        loadMembersIfNeeded()
        val conversation = openConversation ?: return
        viewModelScope.launch {
            val page = repository.messages(conversation.id, cursor = null)
                .valueOr { return@launch notify(it, retry = ::refresh) }
            val incoming = page.items.toModels(conversation)
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val shownIds = current.messages.mapNotNullTo(HashSet()) { it.id }
                val hasGap = page.nextCursor != null && shownIds.isNotEmpty() && incoming.none { it.id in shownIds }
                if (!hasGap) return@update current.copy(messages = mergeMessages(current.messages, incoming))
                olderCursor = page.nextCursor
                val unsent = current.messages.filter { it.id == null }
                current.copy(messages = mergeMessages(unsent, incoming), canLoadMore = true)
            }
            // A sender seen for the first time in this page may have joined since the last fetch.
            loadMembersIfNeeded()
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
            if (result is ApiResult.Failure) notify(result.error, retry = ::loadOlder)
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

    /** Resends a failed message with the same clientMessageId, so the server stores it once. */
    fun retrySend(clientMessageId: String) {
        val content = _state.value as? ChatUiState.Content ?: return
        val failed = content.messages.firstOrNull { it.clientMessageId == clientMessageId && it.status == MessageStatus.FAILED } ?: return
        deliver(failed.clientMessageId, failed.text)
    }

    private fun deliver(clientMessageId: String, text: String) {
        val conversation = openConversation ?: return
        mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.PENDING, conversation.myUserId)))
        viewModelScope.launch {
            when (val result = repository.send(conversation.id, clientMessageId, text)) {
                is ApiResult.Success -> mergeIntoContent(listOf(result.value.toModel(conversation.myUserId)))
                is ApiResult.Failure -> if (result.error.isRetryable) {
                    mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.FAILED, conversation.myUserId)))
                } else {
                    // The server will never accept this message (removed from the family, invalid body,
                    // id reused), so retrying is pointless: drop the bubble and say why.
                    _state.update { current ->
                        if (current is ChatUiState.Content) {
                            current.copy(messages = current.messages.filterNot { it.id == null && it.clientMessageId == clientMessageId })
                        } else current
                    }
                    notify(result.error)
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

    private fun notify(error: ApiError, retry: (() -> Unit)? = null) {
        events.trySend(ChatNotice(chatErrorMessage(error), retry))
    }
}

private fun unsent(clientMessageId: String, text: String, status: MessageStatus, myUserId: String) =
    ChatMessage(id = null, clientMessageId = clientMessageId, text = text, isMine = true, createdAt = null, status = status, senderId = myUserId)

private inline fun <T> ApiResult<T>.valueOr(onFailure: (ApiError) -> Nothing): T = when (this) {
    is ApiResult.Success -> value
    is ApiResult.Failure -> onFailure(error)
}

private fun List<MessageDto>.toModels(conversation: OpenConversation) =
    mergeMessages(emptyList(), map { it.toModel(conversation.myUserId) })

private fun MessageDto.toModel(myUserId: String) = ChatMessage(
    id = id,
    clientMessageId = clientMessageId,
    text = body.orEmpty(),
    isMine = senderId == myUserId,
    createdAt = Instant.parse(createdAt),
    status = MessageStatus.SENT,
    senderId = senderId,
)

/** Only a lost connection or a server fault can succeed on retry; 4xx answers will not change. */
private val ApiError.isRetryable: Boolean
    get() = this == ApiError.Network || (this is ApiError.Unexpected && status != null && status >= 500)

internal fun chatErrorMessage(error: ApiError): String = when {
    error == ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
    error == ApiError.Unauthorized -> "Your session has expired. Sign in again."
    error is ApiError.Validation -> error.message ?: "This message can't be sent."
    (error as? ApiError.Unexpected)?.status == 404 -> "This chat is not available. You may no longer be in this family."
    (error as? ApiError.Unexpected)?.code == "CLIENT_MESSAGE_ID_REUSED" -> "This message conflicts with one already sent."
    else -> "Something went wrong. Please try again."
}
