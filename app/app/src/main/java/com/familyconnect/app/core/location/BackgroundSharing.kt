package com.familyconnect.app.core.location

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal data class BackgroundAccess(val hasLocation: Boolean, val precise: Boolean, val notificationsVisible: Boolean)

internal enum class BackgroundEnd { Stopped, StopUnconfirmed, ShareEnded, PermissionLost, NotificationsOff }

@Singleton
internal class BackgroundSharing @Inject constructor(private val sharing: LocationSharingController) {
    private val _requestedShareId = MutableStateFlow<String?>(null)
    val requestedShareId: StateFlow<String?> = _requestedShareId.asStateFlow()
    private val _runningShareId = MutableStateFlow<String?>(null)
    val runningShareId: StateFlow<String?> = _runningShareId.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun requestForActiveShare() {
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (!active.stopPending) _requestedShareId.value = active.shareId
    }

    fun startFailed() {
        _requestedShareId.value = null
        _notice.value = START_FAILED_MESSAGE
    }

    fun clearNotice() {
        _notice.value = null
    }

    suspend fun run(shareId: String, access: () -> BackgroundAccess): BackgroundEnd {
        _runningShareId.value = shareId
        try {
            val end = publishUntilEnd(shareId, access)
            when (end) {
                BackgroundEnd.ShareEnded -> _notice.value = SHARE_ENDED_MESSAGE
                BackgroundEnd.PermissionLost -> _notice.value = PERMISSION_LOST_MESSAGE
                BackgroundEnd.NotificationsOff -> _notice.value = NOTIFICATIONS_OFF_MESSAGE
                BackgroundEnd.Stopped, BackgroundEnd.StopUnconfirmed -> Unit
            }
            return end
        } finally {
            _runningShareId.value = null
            _requestedShareId.compareAndSet(shareId, null)
        }
    }

    private suspend fun publishUntilEnd(shareId: String, access: () -> BackgroundAccess): BackgroundEnd {
        while (true) {
            endOf(shareId, sharing.state.value, sharing.pendingStopAll.value)?.let { return it }
            val current = access()
            if (!current.notificationsVisible) return BackgroundEnd.NotificationsOff
            val result = try {
                sharing.publishUpdateIfDue(current.hasLocation, current.precise)
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
            when (result) {
                PublishResult.PermissionLost -> return BackgroundEnd.PermissionLost
                PublishResult.ShareEnded -> return BackgroundEnd.ShareEnded
                else -> withTimeoutOrNull(POLL_MS) { awaitEnd(shareId) }
            }
        }
    }

    private suspend fun awaitEnd(shareId: String) =
        combine(sharing.state, sharing.pendingStopAll) { state, stopAll -> endOf(shareId, state, stopAll) }
            .filterNotNull()
            .first()

    private fun endOf(shareId: String, state: LocationSharingState, stopAll: PendingStopAll?): BackgroundEnd? = when {
        stopAll != null -> BackgroundEnd.Stopped
        state is LocationSharingState.Active && state.shareId == shareId ->
            if (state.stopPending) BackgroundEnd.StopUnconfirmed else null
        state is LocationSharingState.Stopping && state.shareId == shareId -> null
        else -> BackgroundEnd.Stopped
    }

    private companion object {
        const val POLL_MS = 5_000L
    }
}

internal const val SHARE_ENDED_MESSAGE = "Location sharing has ended."
internal const val START_FAILED_MESSAGE =
    "Couldn't keep sharing in the background. Updates are sent only while Family Connect is open."
internal const val NOTIFICATIONS_OFF_MESSAGE =
    "Notifications are off, so updates are sent only while Family Connect is open."
