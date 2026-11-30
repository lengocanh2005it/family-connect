package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.repository.notificationrepository.NotificationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
internal class InboxViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<InboxUiState>(InboxUiState.Loading)
    val state = _state.asStateFlow()
    private val _events = Channel<InboxEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private var pageJob: Job? = null

    init { load() }

    /** First load, and Retry from the error state. */
    fun load() {
        pageJob?.cancel()
        _state.value = InboxUiState.Loading
        pageJob = viewModelScope.launch {
            _state.value = when (val result = repository.page(null)) {
                is ApiResult.Success -> result.value.toState()
                is ApiResult.Failure -> InboxUiState.Error(result.error.message())
            }
        }
    }

    /** Pull to refresh: keeps the current rows on screen and on failure. */
    fun refresh() {
        val current = _state.value
        _state.value = when (current) {
            is InboxUiState.Content -> if (current.isRefreshing) return else current.copy(isRefreshing = true, isLoadingMore = false)
            is InboxUiState.Empty -> if (current.isRefreshing) return else current.copy(isRefreshing = true)
            else -> return load()
        }
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            when (val result = repository.page(null)) {
                is ApiResult.Success -> _state.value = result.value.toState()
                is ApiResult.Failure -> {
                    _state.value = current
                    _events.send(InboxEvent.Message(result.error.message()))
                }
            }
        }
    }

    fun loadMore() {
        val current = _state.value as? InboxUiState.Content ?: return
        val cursor = current.nextCursor ?: return
        if (current.isRefreshing || current.isLoadingMore) return
        _state.value = current.copy(isLoadingMore = true, loadMoreFailed = false)
        pageJob = viewModelScope.launch {
            when (val result = repository.page(cursor)) {
                is ApiResult.Success -> updateContent {
                    // A GROUP_MESSAGES row updated in place can move between pages: keep the first copy.
                    val known = it.items.mapTo(HashSet()) { item -> item.id }
                    it.copy(
                        items = it.items + result.value.items.filterNot { item -> item.id in known },
                        nextCursor = result.value.nextCursor,
                        isLoadingMore = false,
                    )
                }
                is ApiResult.Failure -> updateContent { it.copy(isLoadingMore = false, loadMoreFailed = true) }
            }
        }
    }

    /** Marks the row read (if needed), then opens its target. A row whose target was deleted is removed. */
    fun open(item: InboxItem) {
        viewModelScope.launch {
            if (!item.isRead) {
                setRead(setOf(item.id), true)
                when (val result = repository.markRead(item.id)) {
                    is ApiResult.Success -> Unit
                    is ApiResult.Failure -> if (result.error.isNotFound()) {
                        removeRow(item.id)
                        _events.send(InboxEvent.Message(GONE_MESSAGE))
                        return@launch
                    } else {
                        setRead(setOf(item.id), false)
                    }
                }
            }
            _events.send(InboxEvent.Open(item.target))
        }
    }

    fun markAllRead() {
        val current = _state.value as? InboxUiState.Content ?: return
        val unread = current.items.filterNot { it.isRead }.mapTo(HashSet()) { it.id }
        if (unread.isEmpty()) return
        setRead(unread, true)
        viewModelScope.launch {
            val result = repository.markAllRead()
            if (result is ApiResult.Failure) {
                setRead(unread, false)
                _events.send(InboxEvent.Message(result.error.message()))
            }
        }
    }

    private fun setRead(ids: Set<String>, read: Boolean) = updateContent { content ->
        content.copy(items = content.items.map { if (it.id in ids) it.copy(isRead = read) else it })
    }

    private fun removeRow(id: String) = _state.update { state ->
        if (state !is InboxUiState.Content) return@update state
        val items = state.items.filterNot { it.id == id }
        if (items.isEmpty() && state.nextCursor == null) InboxUiState.Empty() else state.copy(items = items)
    }

    private fun updateContent(change: (InboxUiState.Content) -> InboxUiState.Content) =
        _state.update { if (it is InboxUiState.Content) change(it) else it }

    private fun NotificationRepository.Page.toState(): InboxUiState =
        if (items.isEmpty()) InboxUiState.Empty() else InboxUiState.Content(items, nextCursor)

    companion object {
        const val GONE_MESSAGE = "This item is no longer available."
    }
}

private fun ApiError.isNotFound() = this is ApiError.Unexpected && status == 404

internal fun ApiError.message() = when (this) {
    ApiError.Network -> "You're offline. Check your connection and try again."
    else -> "Couldn't update your inbox. Please try again."
}
