package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import com.familyconnect.app.api.notifications.NotificationsRepository
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive

/**
 * The unread count on the map's Inbox button. Polled while the map is visible; the realtime
 * `notification.created` hint (W3-B3) can call [refresh] when it lands.
 */
@HiltViewModel
internal class InboxBadgeViewModel @Inject constructor(
    private val repository: NotificationsRepository,
) : ViewModel() {
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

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
