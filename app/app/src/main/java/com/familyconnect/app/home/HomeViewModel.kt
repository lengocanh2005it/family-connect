package com.familyconnect.app.home

import androidx.lifecycle.ViewModel
import com.familyconnect.app.model.MapMember
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
<<<<<<< Updated upstream
internal class HomeViewModel @Inject constructor() : ViewModel() {
    val mapMembers = (3..6).map { index ->
        MapMember(
            id = "contact-${index - 2}",
            name = "Lorem ipsum %02d".format(index),
            place = "Dolor sit amet.",
            freshness = "Lorem ipsum.",
        )
    }
    val visibleMembers get() = mapMembers
=======
internal class HomeViewModel @Inject constructor(
    private val locationSource: FusedLocationSource,
) : ViewModel() {
    private val _is3D = MutableStateFlow(true)
    val is3D = _is3D.asStateFlow()
    fun toggle3D() { _is3D.value = !_is3D.value }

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
        // Nothing to turn off; keep the status (e.g. the denial message shown before ON_RESUME).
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
        locationJob?.cancel()
        locationJob = null
        _isLocationEnabled.value = _location.value != null
        if (_locationStatus.value == "Getting location…") _locationStatus.value = null
    }

    fun setLocationStatus(message: String?) { _locationStatus.value = message }
>>>>>>> Stashed changes
}
