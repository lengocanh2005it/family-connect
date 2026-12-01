package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.RealtimeDispatcher
import com.familyconnect.app.repository.notificationrepository.NotificationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Feeds the Inbox badge from `GET /v1/notifications/unread-count`. Keeps the last known count on failure. */
@HiltViewModel
internal class UnreadBadgeViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val realtime: RealtimeDispatcher,
) : ViewModel() {
    private val _count = MutableStateFlow(0)
    val count = _count.asStateFlow()
    private var job: Job? = null

    /** Bumped by every reload, so an older answer that arrives late never replaces a newer count. */
    private var generation = 0

    fun refresh() {
        if (job?.isActive == true) return
        job = viewModelScope.launch { reload() }
    }

    /** Refreshes the count on `notification.created` and after a reconnect or resume, while the badge is visible. */
    suspend fun followRealtime() {
        realtime.notifications.conflate().collect { reload() }
    }

    /** Main thread only. */
    private suspend fun reload() {
        val started = ++generation
        val result = repository.unreadCount()
        if (result is ApiResult.Success && started == generation) _count.value = result.value
    }
}
