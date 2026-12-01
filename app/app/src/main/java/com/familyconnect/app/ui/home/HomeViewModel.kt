package com.familyconnect.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.location.Location
import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.ConnectivityMonitor
import com.familyconnect.app.core.device.LocationPermissionProvider
import com.familyconnect.app.core.device.LocationServicesMonitor
import com.familyconnect.app.core.location.CurrentLocationSource
import com.familyconnect.app.core.location.LocationAccess
import com.familyconnect.app.core.location.LocationRecovery
import com.familyconnect.app.core.location.locationAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val locationSource: CurrentLocationSource,
    private val permissionProvider: LocationPermissionProvider,
    locationServices: LocationServicesMonitor,
    connectivity: ConnectivityMonitor,
) : ViewModel() {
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

    // Recovery (#50): the user turned location on and has not turned it off themselves.
    private var wanted = false
    private var wantedPrecise = false
    private var pausedByRecovery = false
    private val permission = MutableStateFlow(permissionProvider.current())
    private val _recovery = MutableStateFlow<LocationRecovery?>(null)
    val recovery = _recovery.asStateFlow()

    private var device: DeviceContext? = null

    init {
        viewModelScope.launch {
            combine(permission, locationServices.enabled, connectivity.state) { _, servicesOn, network ->
                DeviceContext(servicesOn, network)
            }.collect {
                device = it
                reconcile()
            }
        }
    }

    /** Android has no callback for permission changes; the screen calls this on resume and after a request. */
    fun refreshLocationPermission() {
        permission.value = permissionProvider.current()
    }

    /** The user turns location on. */
    fun getCurrentLocation(precise: Boolean) {
        if (locationJob?.isActive == true) return
        wanted = true
        wantedPrecise = precise
        pausedByRecovery = false
        refreshLocationPermission()
        fetch(precise)
        reconcile()
    }

    private fun reconcile() {
        val device = device
        if (!wanted || device == null) {
            _recovery.value = null
            return
        }
        // Read the permission directly: refreshLocationPermission() may not have reached the collector yet.
        val access = locationAccess(permission.value, device.locationServicesOn, device.connectivity, wantedPrecise)
        when (access) {
            is LocationAccess.Stop -> {
                // T04: collect nothing until the cause is fixed. The app keeps running.
                // TODO(#189): once share start/stop (#189) merges, also call its stop path here when a share is
                // active, so a revoked permission ends sharing on the server too (never resumed automatically).
                pausedByRecovery = true
                cancelLocationRequest()
                _isLocationEnabled.value = false
                _location.value = null
                _locationStatus.value = null
                _recovery.value = access.recovery
            }
            is LocationAccess.Collect -> {
                _recovery.value = access.recovery
                if (pausedByRecovery || access.precise != requestedPreciseLocation) {
                    // Resume after a fix in settings, or re-fetch at the granularity now allowed.
                    pausedByRecovery = false
                    locationJob?.cancel()
                    fetch(access.precise)
                }
            }
        }
    }

    private fun fetch(precise: Boolean) {
        _isLocationEnabled.value = true
        requestedPreciseLocation = precise
        locationJob = viewModelScope.launch {
            _locationStatus.value = "Getting location…"
            try {
                _location.value = withTimeout(15_000) { locationSource.currentLocation(precise) }
                _locationStatus.value = null
            } catch (_: TimeoutCancellationException) {
                _isLocationEnabled.value = _location.value != null
                wanted = _isLocationEnabled.value
                _locationStatus.value = "Location request timed out. Try again outdoors."
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _isLocationEnabled.value = _location.value != null
                wanted = _isLocationEnabled.value
                _locationStatus.value = error.message ?: "Unable to get your location. Check GPS and try again."
            }
        }
    }

    /** The user turns location off. No recovery banner, no automatic resume. */
    fun turnOffLocation() {
        wanted = false
        pausedByRecovery = false
        _recovery.value = null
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

    private data class DeviceContext(
        val locationServicesOn: Boolean,
        val connectivity: Connectivity,
    )
}
