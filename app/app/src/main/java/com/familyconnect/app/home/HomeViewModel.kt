package com.familyconnect.app.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.location.Location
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

    var centeredLocationTime: Long? = null
    var mapCamera: org.maplibre.android.camera.CameraPosition? = null

    private val _location = MutableStateFlow<Location?>(null)
    val location = _location.asStateFlow()
    private val _locationStatus = MutableStateFlow<String?>(null)
    val locationStatus = _locationStatus.asStateFlow()
    private var locationJob: Job? = null

    fun getCurrentLocation(precise: Boolean) {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            _locationStatus.value = "Getting location…"
            try {
                _location.value = withTimeout(15_000) { locationSource.currentLocation(precise) }
                _locationStatus.value = null
            } catch (_: TimeoutCancellationException) {
                _locationStatus.value = "Location request timed out. Try again outdoors."
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _locationStatus.value = error.message ?: "Unable to get your location. Check GPS and try again."
            }
        }
    }

    fun cancelLocationRequest() {
        locationJob?.cancel()
        locationJob = null
        if (_locationStatus.value == "Getting location…") _locationStatus.value = null
    }

    fun setLocationStatus(message: String?) { _locationStatus.value = message }
}
