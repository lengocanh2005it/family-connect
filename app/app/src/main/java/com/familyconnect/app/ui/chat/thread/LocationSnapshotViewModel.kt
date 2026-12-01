package com.familyconnect.app.ui.chat.thread

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.CurrentLocation
import com.familyconnect.app.model.ChatLocation
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal sealed interface SnapshotUiState {
    /** Nothing in progress: the composer shows its normal actions. */
    data object Idle : SnapshotUiState

    /** Taking one fix. */
    data object Locating : SnapshotUiState

    /** The fix to confirm before it is sent. Nothing is sent until the user taps Send. */
    data class Preview(val location: ChatLocation, val precise: Boolean) : SnapshotUiState

    /** No permission: [permanently] when Android will not ask again, so only Settings can grant it. */
    data class PermissionDenied(val permanently: Boolean) : SnapshotUiState

    data class Failed(val message: String) : SnapshotUiState
}

/**
 * "Share my location" in the chat composer (F18, W3-T5). Takes one foreground fix, shows it for
 * confirmation, and hands it to the chat to send as a fixed snapshot. It never tracks: one tap, one
 * fix, and nothing runs after the preview closes (T09).
 */
@HiltViewModel
internal class LocationSnapshotViewModel @Inject constructor(
    private val currentLocation: CurrentLocation,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow<SnapshotUiState>(SnapshotUiState.Idle)
    val state = _state.asStateFlow()
    private var job: Job? = null

    /** Called once a location permission is granted; [precise] is whether it is the fine one. */
    fun locate(precise: Boolean) {
        if (job?.isActive == true) return
        _state.value = SnapshotUiState.Locating
        job = viewModelScope.launch {
            _state.value = try {
                val fix = withTimeout(FIX_TIMEOUT_MS) { currentLocation.fix(precise) }
                val location = ChatLocation(fix.lat, fix.lon, fix.accuracyMeters, fix.capturedAt)
                if (location.isValid) SnapshotUiState.Preview(location, precise)
                else SnapshotUiState.Failed(NO_FIX)
            } catch (_: TimeoutCancellationException) {
                SnapshotUiState.Failed("Could not get your location in time. Try again outdoors.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                SnapshotUiState.Failed(NO_FIX)
            }
        }
    }

    fun permissionDenied(permanently: Boolean) {
        _state.value = SnapshotUiState.PermissionDenied(permanently)
    }

    /**
     * The snapshot to send, or null when there is no preview. A preview left open past [MAX_AGE] is
     * too old to describe "where I am": it is dropped and the user is asked to try again.
     */
    fun confirm(): ChatLocation? {
        val preview = _state.value as? SnapshotUiState.Preview ?: return null
        val age = Duration.between(preview.location.capturedAt, clock.instant())
        if (age > MAX_AGE) {
            _state.value = SnapshotUiState.Failed("That location is more than 2 minutes old. Try again.")
            return null
        }
        _state.value = SnapshotUiState.Idle
        return preview.location
    }

    /** Closes the preview or message and stops a fix in progress. */
    fun dismiss() {
        job?.cancel()
        _state.value = SnapshotUiState.Idle
    }

    companion object {
        const val FIX_TIMEOUT_MS = 15_000L
        val MAX_AGE: Duration = Duration.ofMinutes(2)
        private const val NO_FIX = "Could not get your location. Check that location is on and try again."
    }
}
