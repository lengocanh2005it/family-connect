package com.familyconnect.app.ui.inbox

import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.model.InboxTarget

internal sealed interface InboxUiState {
    data object Loading : InboxUiState
    data class Content(
        val items: List<InboxItem>,
        val nextCursor: String?,
        val isRefreshing: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreFailed: Boolean = false,
    ) : InboxUiState {
        val hasUnread get() = items.any { !it.isRead }
    }
    data class Empty(val isRefreshing: Boolean = false) : InboxUiState
    data class Error(val message: String) : InboxUiState
}

internal sealed interface InboxEvent {
    data class Open(val target: InboxTarget) : InboxEvent
    data class Message(val text: String) : InboxEvent
}
