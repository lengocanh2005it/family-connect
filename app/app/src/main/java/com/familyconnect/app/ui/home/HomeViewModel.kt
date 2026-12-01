package com.familyconnect.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.location.Location
import com.familyconnect.app.core.location.FusedLocationSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val locationSource: FusedLocationSource,
) : ViewModel() {
    private val _is3D = MutableStateFlow(true)
    val is3D = _is3D.asStateFlow()
    fun toggle3D() { _is3D.value = !_is3D.value }

    private val _recenterRequests = MutableStateFlow(0)
    val recenterRequests = _recenterRequests.asStateFlow()
    fun recenterOnMe() { _recenterRequests.value++ }
    fun clearRecenterRequest() { _recenterRequests.value = 0 }

    /** A point to center the map on once, such as a location snapshot opened from chat (T09). */
    private val _focus = MutableStateFlow<org.maplibre.android.geometry.LatLng?>(null)
    val focus = _focus.asStateFlow()
    fun focusOn(lat: Double, lon: Double) { _focus.value = org.maplibre.android.geometry.LatLng(lat, lon) }
    fun clearFocus() { _focus.value = null }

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
}
