package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.notifications.NotificationsRepository
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.core.realtime.refetchSignals
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The unread count on the map's Inbox button. Refetched on a notification or chat hint; the poll
 * while the map is visible covers hints lost offline.
 */
@HiltViewModel
internal class InboxBadgeViewModel @Inject constructor(
    private val repository: NotificationsRepository,
    hints: RealtimeHints,
) : ViewModel() {
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    init {
        viewModelScope.launch { hints.refetchSignals(::changesInbox).collect { refresh() } }
    }

    suspend fun refreshWhileVisible() {
        while (currentCoroutineContext().isActive) {
            refresh()
            delay(REFRESH_INTERVAL_MS)
        }
    }

    /** A failure keeps the last count: a stale badge is better than a flicker to zero. */
    suspend fun refresh() {
        (repository.unreadCount() as? ApiResult.Success)?.let { _count.value = it.value }
    }

    companion object {
        const val REFRESH_INTERVAL_MS = 30_000L
    }
}

/** A new message may add to a chat row before its `notification.created` hint arrives, so both count. */
internal fun changesInbox(event: RealtimeEvent): Boolean =
    event is RealtimeEvent.NotificationCreated || event is RealtimeEvent.MessageCreated
