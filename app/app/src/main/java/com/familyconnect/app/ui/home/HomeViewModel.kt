package com.familyconnect.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.location.Location
import com.familyconnect.app.core.location.FusedLocationSource
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.PublishErrorKind
import com.familyconnect.app.core.location.PERMISSION_LOST_MESSAGE
import com.familyconnect.app.core.location.PublishResult
import com.familyconnect.app.core.location.StopShareResult
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.api.location.PlacesRepository
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal sealed interface MapPlacesState {
    val places: List<SavedPlace>

    data object Loading : MapPlacesState {
        override val places = emptyList<SavedPlace>()
    }

    data class Content(override val places: List<SavedPlace>) : MapPlacesState
    data class Failure(override val places: List<SavedPlace>) : MapPlacesState
}

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val locationSource: FusedLocationSource,
    private val sharing: LocationSharingController,
    background: BackgroundSharing,
    private val families: FamilyRepository,
    private val places: PlacesRepository,
) : ViewModel() {
    private val _savedPlaces = MutableStateFlow<MapPlacesState>(MapPlacesState.Loading)
    val savedPlaces = _savedPlaces.asStateFlow()
    private var placesFamilyId: String? = null
    private var completedPlaces = emptyList<SavedPlace>()
    private var placesJob: Job? = null

    fun refreshPlaces() {
        placesJob?.cancel()
        _savedPlaces.value = MapPlacesState.Loading
        placesJob = viewModelScope.launch {
            var familyId: String? = null
            val state = try {
                when (val result = families.list()) {
                    is ApiResult.Success -> {
                        familyId = result.value.singleOrNull()?.id
                        loadPlaces(familyId)
                    }
                    is ApiResult.Failure -> MapPlacesState.Failure(emptyList())
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                MapPlacesState.Failure(emptyList())
            }
            ensureActive()
            placesFamilyId = familyId
            completedPlaces = state.places
            _savedPlaces.value = state
        }
    }

    private suspend fun loadPlaces(familyId: String?): MapPlacesState {
        if (familyId == null) return MapPlacesState.Content(emptyList())
        return when (val result = places.places(familyId)) {
            is ApiResult.Success -> MapPlacesState.Content(result.value)
            is ApiResult.Failure -> {
                val cached = if (result.error == ApiError.Network && familyId == placesFamilyId) {
                    completedPlaces
                } else {
                    emptyList()
                }
                MapPlacesState.Failure(cached)
            }
        }
    }

    val sharingState: StateFlow<LocationSharingState> = sharing.state
    val backgroundShareId: StateFlow<String?> = background.runningShareId
    private val _shareMessage = MutableStateFlow<UiText?>(null)
    val shareMessage = _shareMessage.asStateFlow()
    fun clearShareMessage() { _shareMessage.value = null }

    fun stopSharing() {
        viewModelScope.launch {
            _shareMessage.value = when (val result = sharing.stopSharing()) {
                StopShareResult.Stopped -> UiText(R.string.share_stopped_toast)
                is StopShareResult.Failed -> when (result.error) {
                    ApiError.AppUpdateRequired -> UiText(R.string.share_stop_update_required)
                    ApiError.Unauthorized -> UiText(R.string.share_stop_unauthorized)
                    else -> UiText(R.string.share_stop_failed)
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
                _shareMessage.value = UiText(R.string.share_stopped_toast)
            }
        }
    }

    fun retryRestoreShare() {
        if (sharing.state.value !is LocationSharingState.RestoreFailed) return
        viewModelScope.launch { sharing.retryRestore() }
    }

    fun retryPendingSample(hasPermission: Boolean, precise: Boolean) {
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (active.stopPending || active.pendingSample == null || active.publishError != PublishErrorKind.Uncertain) return
        viewModelScope.launch {
            _shareMessage.value = when (val result = sharing.publishUpdate(hasPermission, precise)) {
                PublishResult.Sent -> UiText(R.string.share_location_sent)
                PublishResult.ShareEnded -> UiText(R.string.share_location_ended)
                PublishResult.PermissionLost -> PERMISSION_LOST_MESSAGE
                is PublishResult.Failed -> result.message
                PublishResult.Busy -> null
            }
        }
    }


    private val _is3D = MutableStateFlow(true)
    val is3D = _is3D.asStateFlow()
    fun toggle3D() { _is3D.value = !_is3D.value }

    private val _recenterRequests = MutableStateFlow(0)
    val recenterRequests = _recenterRequests.asStateFlow()
    fun recenterOnMe() { _recenterRequests.value++ }
    fun clearRecenterRequest() { _recenterRequests.value = 0 }

    private var centerOnNextFix = false

    /** True once for each location request, unless [keepCamera] was called while it was running. */
    fun takeCenterOnFix(): Boolean = centerOnNextFix.also { centerOnNextFix = false }

    /** The camera now shows something the user chose, so a fix that arrives late must not move it. */
    fun keepCamera() { centerOnNextFix = false }

    var mapCamera: org.maplibre.android.camera.CameraPosition? = null

    private val _location = MutableStateFlow<Location?>(null)
    val location = _location.asStateFlow()
    private val _locationStatus = MutableStateFlow<UiText?>(null)
    val locationStatus = _locationStatus.asStateFlow()
    private var locationJob: Job? = null
    private var requestedPreciseLocation = false
    private val _isLocationEnabled = MutableStateFlow(false)
    val isLocationEnabled = _isLocationEnabled.asStateFlow()

    fun getCurrentLocation(precise: Boolean) {
        if (locationJob?.isActive == true) return
        _isLocationEnabled.value = true
        centerOnNextFix = true
        requestedPreciseLocation = precise
        locationJob = viewModelScope.launch {
            _locationStatus.value = LOCATION_GETTING
            try {
                _location.value = withTimeout(15_000) { locationSource.currentLocation(precise) }
                _locationStatus.value = null
            } catch (_: TimeoutCancellationException) {
                _isLocationEnabled.value = _location.value != null
                _locationStatus.value = UiText(R.string.location_request_timed_out)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _isLocationEnabled.value = _location.value != null
                _locationStatus.value = UiText(R.string.warning_location_unavailable)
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
    }

    fun cancelLocationRequest() {
        if (locationJob?.isActive == true) {
            _isLocationEnabled.value = _location.value != null
        }
        locationJob?.cancel()
        locationJob = null
        if (_locationStatus.value == LOCATION_GETTING) _locationStatus.value = null
    }

    fun setLocationStatus(message: UiText?) { _locationStatus.value = message }

    private companion object {
        val LOCATION_GETTING = UiText(R.string.location_getting)
    }
}
