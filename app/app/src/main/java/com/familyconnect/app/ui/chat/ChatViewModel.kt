package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface ChatUiState {
    data object Loading : ChatUiState
    data class Error(val message: String) : ChatUiState
    data class Content(
        val messages: List<ChatMessage>,
        val canLoadMore: Boolean,
        val loadingOlder: Boolean = false,
    ) : ChatUiState
}

private data class OpenConversation(val id: String, val myUserId: String)

/** The family group chat (F16). Server time and id decide the order, never the phone clock. */
@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState["familyId"])
    val title: String = savedState["name"] ?: "Family chat"
    val draft = savedState.getStateFlow("draft", "")

    private val _state = MutableStateFlow<ChatUiState>(ChatUiState.Loading)
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var open: OpenConversation? = null
    private var olderCursor: String? = null

    init {
        load()
    }

    fun updateDraft(value: String) {
        savedState["draft"] = value
    }

    fun retry() {
        _state.value = ChatUiState.Loading
        load()
    }

    private fun load() = viewModelScope.launch {
        val conversation = open ?: run {
            val me = repository.myUserId().valueOr { return@launch fail(it) }
            val group = repository.groupConversation(familyId).valueOr { return@launch fail(it) }
            OpenConversation(group.id, me).also { open = it }
        }
        val page = repository.messages(conversation.id, cursor = null).valueOr { return@launch fail(it) }
        olderCursor = page.nextCursor
        val messages = mergeMessages(emptyList(), page.items.map { it.toModel(conversation.myUserId) })
        _state.value = ChatUiState.Content(messages, page.nextCursor != null)
    }

    /** Fetches the newest page and merges it in. Called when the screen resumes. */
    fun refresh() {
        val conversation = open ?: return
        viewModelScope.launch {
            val page = (repository.messages(conversation.id, cursor = null) as? ApiResult.Success)?.value ?: return@launch
            mergeIntoContent(page.items.map { it.toModel(conversation.myUserId) })
        }
    }

    fun loadOlder() {
        val conversation = open ?: return
        val cursor = olderCursor ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.loadingOlder) return
        _state.value = content.copy(loadingOlder = true)
        viewModelScope.launch {
            val page = (repository.messages(conversation.id, cursor) as? ApiResult.Success)?.value
            if (page != null) olderCursor = page.nextCursor
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val merged = page?.let { mergeMessages(current.messages, it.items.map { m -> m.toModel(conversation.myUserId) }) }
                current.copy(messages = merged ?: current.messages, canLoadMore = olderCursor != null, loadingOlder = false)
            }
        }
    }

    fun send() {
        val text = draft.value.trim()
        if (text.isEmpty() || _state.value !is ChatUiState.Content) return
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
        val conversation = open ?: return
        mergeIntoContent(listOf(ChatMessage(null, clientMessageId, text, true, null, MessageStatus.PENDING)))
        viewModelScope.launch {
            when (val result = repository.send(conversation.id, clientMessageId, text)) {
                is ApiResult.Success -> mergeIntoContent(listOf(result.value.toModel(conversation.myUserId)))
                is ApiResult.Failure -> mergeIntoContent(
                    listOf(ChatMessage(null, clientMessageId, text, true, null, MessageStatus.FAILED)),
                )
            }
        }
    }

    private fun mergeIntoContent(incoming: List<ChatMessage>) = _state.update { current ->
        if (current is ChatUiState.Content) current.copy(messages = mergeMessages(current.messages, incoming)) else current
    }

    private fun fail(error: ApiError) {
        _state.value = ChatUiState.Error(chatErrorMessage(error))
    }
}

private inline fun <T> ApiResult<T>.valueOr(onFailure: (ApiError) -> Nothing): T = when (this) {
    is ApiResult.Success -> value
    is ApiResult.Failure -> onFailure(error)
}

private fun MessageDto.toModel(myUserId: String) = ChatMessage(
    id = id,
    clientMessageId = clientMessageId,
    text = body.orEmpty(),
    isMine = senderId == myUserId,
    createdAt = Instant.parse(createdAt),
    status = MessageStatus.SENT,
)

internal fun chatErrorMessage(error: ApiError): String = when {
    error == ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
    error == ApiError.Unauthorized -> "Your session has expired. Sign in again."
    (error as? ApiError.Unexpected)?.status == 404 -> "This chat is not available. You may no longer be in this family."
    else -> "Something went wrong. Please try again."
}
