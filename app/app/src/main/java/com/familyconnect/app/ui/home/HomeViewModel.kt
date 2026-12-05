package com.familyconnect.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.location.Location
import com.familyconnect.app.core.location.FusedLocationSource
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.PublishErrorKind
import com.familyconnect.app.core.location.PublishResult
import com.familyconnect.app.core.location.StopShareResult
import com.familyconnect.app.core.network.ApiError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Duration
import java.time.Instant

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val locationSource: FusedLocationSource,
    private val sharing: LocationSharingController,
) : ViewModel() {
    val sharingState: StateFlow<LocationSharingState> = sharing.state
    private val _shareMessage = MutableStateFlow<String?>(null)
    val shareMessage = _shareMessage.asStateFlow()
    fun clearShareMessage() { _shareMessage.value = null }

    fun stopSharing() {
        viewModelScope.launch {
            _shareMessage.value = when (val result = sharing.stopSharing()) {
                StopShareResult.Stopped -> "Stopped sharing your location."
                is StopShareResult.Failed -> when (result.error) {
                    ApiError.AppUpdateRequired -> "Update the app to stop sharing your location."
                    ApiError.Unauthorized -> "Your session expired. Sign in again to stop sharing."
                    else -> "Couldn't stop sharing. Tap Stop again to retry."
                }
                StopShareResult.Busy -> null
            }
        }
    }

    fun retryPendingStopIfNeeded() {
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (!active.stopPending && !sharing.hasExpired(active)) return
        viewModelScope.launch {
            if (sharing.stopSharing() == StopShareResult.Stopped) {
                _shareMessage.value = "Stopped sharing your location."
            }
        }
    }

    fun retryRestoreShare() {
        if (sharing.state.value !is LocationSharingState.RestoreFailed) return
        viewModelScope.launch { sharing.retryRestore() }
    }

    fun retryPendingSample() {
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (active.stopPending || active.pendingSample == null || active.publishError != PublishErrorKind.Uncertain) return
        viewModelScope.launch {
            _shareMessage.value = when (val result = sharing.publishUpdate(hasPermission = false, precise = false)) {
                PublishResult.Sent -> "Location sent."
                PublishResult.ShareEnded -> "Location sharing has ended."
                is PublishResult.Failed -> result.message
                PublishResult.Busy -> null
            }
        }
    }

    fun publishShareUpdateIfDue(hasPermission: Boolean, precise: Boolean) {
        if (!_isLocationEnabled.value) return
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (active.stopPending || shareUpdateJob?.isActive == true) return
        val now = Instant.now()
        val last = listOfNotNull(active.lastSentAt, lastShareAttempt).maxOrNull()
        if (last != null && Duration.between(last, now) < SHARE_REFRESH) return
        lastShareAttempt = now
        shareUpdateJob = viewModelScope.launch {
            if (sharing.publishUpdate(hasPermission, precise) == PublishResult.ShareEnded) {
                _shareMessage.value = "Location sharing has ended."
            }
        }
    }
    private var shareUpdateJob: Job? = null
    private var lastShareAttempt: Instant? = null

    private val _is3D = MutableStateFlow(true)
    val is3D = _is3D.asStateFlow()
    fun toggle3D() { _is3D.value = !_is3D.value }

    private val _recenterRequests = MutableStateFlow(0)
    val recenterRequests = _recenterRequests.asStateFlow()
    fun recenterOnMe() { _recenterRequests.value++ }
    fun clearRecenterRequest() { _recenterRequests.value = 0 }

    var centeredLocationTime: Long? = null
    var mapCamera: org.maplibre.android.camera.CameraPosition? = null

    private val _location = MutableStateFlow<Location?>(null)
    val location = _location.asStateFlow()
    private val _locationStatus = MutableStateFlow<String?>(null)
    val locationStatus = _locationStatus.asStateFlow()
    private var locationJob: Job? = null
    private var requestedPreciseLocation = false
    private val _isLocationEnabled = MutableStateFlow(false)
    val isLocationEnabled = _isLocationEnabled.asStateFlow()

    fun getCurrentLocation(precise: Boolean) {
        if (locationJob?.isActive == true) return
        _isLocationEnabled.value = true
        requestedPreciseLocation = precise
        locationJob = viewModelScope.launch {
            _locationStatus.value = "Getting location…"
            try {
                _location.value = withTimeout(15_000) { locationSource.currentLocation(precise) }
                _locationStatus.value = null
            } catch (_: TimeoutCancellationException) {
                _isLocationEnabled.value = _location.value != null
                _locationStatus.value = "Location request timed out. Try again outdoors."
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _isLocationEnabled.value = _location.value != null
                _locationStatus.value = error.message ?: "Unable to get your location. Check GPS and try again."
            }
        }
    }

    fun updateLocationPermission(precise: Boolean, approximate: Boolean) {
        if (!_isLocationEnabled.value) return
        if ((!precise && !approximate) || (requestedPreciseLocation && !precise)) {
            turnOffLocation()
        }
    }

    fun turnOffLocation() {
        when (val current = sharing.state.value) {
            is LocationSharingState.Active -> if (!current.stopPending) stopSharing()
            is LocationSharingState.Starting -> sharing.cancelStart()
            else -> Unit
        }
        cancelLocationRequest()
        _isLocationEnabled.value = false
        _location.value = null
        _locationStatus.value = null
        centeredLocationTime = null
    }

    fun cancelLocationRequest() {
        if (locationJob?.isActive == true) {
            _isLocationEnabled.value = _location.value != null
        }
        locationJob?.cancel()
        locationJob = null
        if (_locationStatus.value == "Getting location…") _locationStatus.value = null
    }

    fun setLocationStatus(message: String?) { _locationStatus.value = message }

    private companion object {
        val SHARE_REFRESH: Duration = Duration.ofSeconds(30)
    }
}
