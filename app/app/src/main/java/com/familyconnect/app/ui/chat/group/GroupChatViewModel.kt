package com.familyconnect.app.ui.chat.group

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.chatrepository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface GroupChatUiState {
    data object Loading : GroupChatUiState
    data class Failed(val error: ApiError) : GroupChatUiState
    data class Ready(
        val conversationId: String,
        val myUserId: String,
        val messages: List<ChatItem>,
        /** Null when there are no older messages. */
        val olderCursor: String?,
        val loadingOlder: Boolean = false,
        val olderFailed: Boolean = false,
    ) : GroupChatUiState
}

@HiltViewModel
internal class GroupChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState["familyId"])
    private val _state = MutableStateFlow<GroupChatUiState>(GroupChatUiState.Loading)
    val state = _state.asStateFlow()
    val draft = savedState.getStateFlow(DRAFT, "")

    init { load() }

    fun load() {
        if (_state.value is GroupChatUiState.Ready) return
        _state.value = GroupChatUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = loadNewest()) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> GroupChatUiState.Failed(result.error)
            }
        }
    }

    fun updateDraft(value: String) { savedState[DRAFT] = value }

    fun send() {
        val ready = _state.value as? GroupChatUiState.Ready ?: return
        val body = draft.value.trim()
        if (body.isEmpty() || body.length > MAX_BODY) return
        val pending = ChatItem(UUID.randomUUID().toString(), body, ready.myUserId, DeliveryStatus.Pending)
        savedState[DRAFT] = ""
        updateReady { it.copy(messages = it.messages + pending) }
        deliver(ready.conversationId, pending)
    }

    /** Sends a failed message again with the same clientMessageId, so the server stores it at most once. */
    fun retry(clientMessageId: String) {
        val ready = _state.value as? GroupChatUiState.Ready ?: return
        val failed = ready.messages.firstOrNull {
            it.clientMessageId == clientMessageId && it.status == DeliveryStatus.Failed
        } ?: return
        setStatus(clientMessageId, DeliveryStatus.Pending)
        deliver(ready.conversationId, failed)
    }

    fun loadOlder() {
        val ready = _state.value as? GroupChatUiState.Ready ?: return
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

    /** Fetches the newest page and merges it, e.g. after a realtime hint. Keeps the older-page cursor. */
    fun refresh() {
        val ready = _state.value as? GroupChatUiState.Ready ?: return
        viewModelScope.launch {
            val page = repository.messages(ready.conversationId, null) as? ApiResult.Success ?: return@launch
            updateReady { it.copy(messages = ChatTimeline.merge(it.messages, page.value.items)) }
        }
    }

    private suspend fun loadNewest(): ApiResult<GroupChatUiState.Ready> {
        val me = when (val result = repository.myUserId()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        val conversationId = when (val result = repository.groupConversationId(familyId)) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        return when (val page = repository.messages(conversationId, null)) {
            is ApiResult.Failure -> page
            is ApiResult.Success -> ApiResult.Success(
                GroupChatUiState.Ready(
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

    private fun updateReady(transform: (GroupChatUiState.Ready) -> GroupChatUiState.Ready) {
        _state.update { if (it is GroupChatUiState.Ready) transform(it) else it }
    }

    companion object {
        /** Server limit from SendMessageDto (MaxLength counts UTF-16 units, like String.length). */
        const val MAX_BODY = 4000
        private const val DRAFT = "draft"
    }
}
