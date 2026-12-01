package com.familyconnect.app.ui.home.share

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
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
    data class Sharing(val share: ActiveShare, val stopping: Boolean = false, val stopError: String? = null) : SharingStatusUiState
}

/** Drives the always-visible Stop button on the map (F06). */
@HiltViewModel
internal class SharingStatusViewModel @Inject constructor(
    private val sessions: ShareSessionRepository,
    @DeviceZoneClock private val clock: Clock,
) : ViewModel() {
    private data class StopState(val stopping: Boolean = false, val error: String? = null)
    private val stop = MutableStateFlow(StopState())

    val state: StateFlow<SharingStatusUiState> = combine(sessions.activeShare, stop.asStateFlow()) { share, stop ->
        if (share == null) SharingStatusUiState.NotSharing else SharingStatusUiState.Sharing(share, stop.stopping, stop.error)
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

    fun stopSharing() {
        if (stop.value.stopping || sessions.activeShare.value == null) return
        stop.value = StopState(stopping = true)
        viewModelScope.launch {
            val result = sessions.stop()
            stop.value = if (result is ApiResult.Success) StopState() else StopState(error = "Couldn't stop sharing. Tap Stop again.")
        }
    }
}
