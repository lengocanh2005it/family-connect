package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.notificationrepository.NotificationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Feeds the Inbox badge from `GET /v1/notifications/unread-count`. Keeps the last known count on failure. */
@HiltViewModel
internal class UnreadBadgeViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {
    private val _count = MutableStateFlow(0)
    val count = _count.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val result = repository.unreadCount()
            if (result is ApiResult.Success) _count.value = result.value
        }
    }
}
