package com.familyconnect.app.ui.home.share

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.lifecycle.AppForegroundTracker
import com.familyconnect.app.core.lifecycle.BackgroundGap
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface SharingStatusUiState {
    data object NotSharing : SharingStatusUiState

    /** [pausedFor] is set after the app came back from the background during this share (F07 banner). */
    data class Sharing(
        val share: ActiveShare,
        val stopping: Boolean = false,
        val stopError: String? = null,
        val pausedFor: Duration? = null,
    ) : SharingStatusUiState
}

/** Drives the always-visible Stop button on the map (F06). */
@HiltViewModel
internal class SharingStatusViewModel @Inject constructor(
    private val sessions: ShareSessionRepository,
    @DeviceZoneClock private val clock: Clock,
    private val foreground: AppForegroundTracker,
) : ViewModel() {
    private data class StopState(val stopping: Boolean = false, val error: String? = null)
    private val stop = MutableStateFlow(StopState())

    /** When this screen first saw the current share, so a background gap from before it started is ignored. */
    private var seen: Pair<String, Instant>? = null

    val state: StateFlow<SharingStatusUiState> =
        combine(sessions.activeShare, stop.asStateFlow(), foreground.lastGap) { share, stop, gap ->
            if (share == null) {
                SharingStatusUiState.NotSharing
            } else {
                SharingStatusUiState.Sharing(share, stop.stopping, stop.error, pausedDuring(share, gap))
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SharingStatusUiState.NotSharing)

    init {
        // The server ends the share at expiry; drop the local Stop button at the same moment.
        viewModelScope.launch {
            // Brings the Stop bar back after process death (an expired share is dropped instead).
            sessions.restore()
            sessions.activeShare.collectLatest { share ->
                if (share != null) {
                    delay(Duration.between(clock.instant(), share.expiresAt).toMillis().coerceAtLeast(0))
                    sessions.expire(share.id)
                }
            }
        }
    }

    /** Hides the "updates paused" banner until the app goes to the background again. */
    fun dismissPauseNotice() = foreground.dismiss()

    /**
     * The gap counts when it ended while this share was running and was long enough to miss an update.
     * Shorter trips out of the app (a notification, a quick switch) are not worth a banner.
     */
    private fun pausedDuring(share: ActiveShare, gap: BackgroundGap?): Duration? {
        val since = seen?.takeIf { it.first == share.id }?.second ?: clock.instant().also { seen = share.id to it }
        if (gap == null || !gap.until.isAfter(since) || gap.until.isAfter(share.expiresAt)) return null
        return gap.length.takeIf { it >= FixedUpdatePolicy.INTERVAL }
    }

    fun stopSharing() {
        if (stop.value.stopping || sessions.activeShare.value == null) return
        stop.value = StopState(stopping = true)
        viewModelScope.launch {
            val result = sessions.stop()
            stop.value = if (result is ApiResult.Success) StopState() else StopState(error = "Couldn't stop sharing. Tap Stop again.")
        }
    }
}
