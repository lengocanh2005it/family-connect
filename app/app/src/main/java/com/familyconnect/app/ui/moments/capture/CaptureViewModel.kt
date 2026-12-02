package com.familyconnect.app.ui.moments.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.ui.home.share.DeviceZoneClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@HiltViewModel
internal class CaptureViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val photoStore: CapturePhotoStore,
    private val locationSource: LocationFixSource,
    @DeviceZoneClock private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(restore())
    val state = _state.asStateFlow()
    private var locationJob: Job? = null

    fun preparePhoto(): String? = try {
        photoStore.newPhoto().also { savedState[PENDING_URI] = it }
    } catch (_: Exception) {
        update { it.copy(message = "Unable to prepare storage for the photo.") }
        null
    }

    fun onPhotoResult(saved: Boolean) {
        val pending = savedState.get<String>(PENDING_URI) ?: return
        savedState[PENDING_URI] = null
        if (!saved) {
            photoStore.delete(pending)
            return
        }
        _state.value.photo?.let { photoStore.delete(it.uri) }
        update { it.copy(photo = CapturedPhoto(pending, clock.millis()), message = null) }
        if (_state.value.place != PlaceState.Off) locate()
    }

    fun onCameraUnavailable() {
        savedState.get<String>(PENDING_URI)?.let(photoStore::delete)
        savedState[PENDING_URI] = null
        update { it.copy(message = "No camera app is available on this device.") }
    }

    fun enableLocation(precise: Boolean) {
        savedState[PRECISE] = precise
        if (_state.value.photo == null) update { it.copy(place = PlaceState.Waiting, message = null) }
        else locate()
    }

    fun disableLocation() {
        locationJob?.cancel()
        update { it.copy(place = PlaceState.Off) }
    }

    fun onLocationDenied() {
        disableLocation()
        update { it.copy(message = "Location permission was denied. The photo is kept without a place.") }
    }

    fun retryLocation() {
        if (_state.value.place is PlaceState.Failed && _state.value.photo != null) locate()
    }

    fun discardPhoto() {
        locationJob?.cancel()
        _state.value.photo?.let { photoStore.delete(it.uri) }
        update {
            it.copy(photo = null, place = if (it.place == PlaceState.Off) PlaceState.Off else PlaceState.Waiting)
        }
    }

    fun updateCaption(value: String) = update { it.copy(caption = value.take(CAPTION_MAX_LENGTH)) }

    fun dismissMessage() = update { it.copy(message = null) }

    override fun onCleared() {
        _state.value.photo?.let { photoStore.delete(it.uri) }
        savedState.get<String>(PENDING_URI)?.let(photoStore::delete)
    }

    private fun locate() {
        locationJob?.cancel()
        val precise = savedState.get<Boolean>(PRECISE) ?: false
        update { it.copy(place = PlaceState.Locating) }
        locationJob = viewModelScope.launch {
            val next = try {
                PlaceState.Attached(withTimeout(LOCATION_TIMEOUT_MS) { locationSource.current(precise) }, precise)
            } catch (_: TimeoutCancellationException) {
                PlaceState.Failed("Location timed out. Try again near a window or outdoors.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                PlaceState.Failed("Unable to get your location. Check that location is turned on.")
            }
            update { it.copy(place = next) }
        }
    }

    private inline fun update(transform: (CaptureUiState) -> CaptureUiState) {
        val next = transform(_state.value)
        _state.value = next
        persist(next)
    }

    private fun persist(state: CaptureUiState) {
        savedState[PHOTO_URI] = state.photo?.uri
        savedState[PHOTO_TAKEN_AT] = state.photo?.takenAtMillis
        savedState[CAPTION] = state.caption
        savedState[PLACE_ON] = state.place != PlaceState.Off
        val attached = state.place as? PlaceState.Attached
        savedState[FIX_LAT] = attached?.fix?.latitude
        savedState[FIX_LON] = attached?.fix?.longitude
        savedState[FIX_ACCURACY] = attached?.fix?.accuracyMeters
    }

    private fun restore(): CaptureUiState {
        val uri = savedState.get<String>(PHOTO_URI)
        val takenAt = savedState.get<Long>(PHOTO_TAKEN_AT)
        val photo = if (uri != null && takenAt != null) CapturedPhoto(uri, takenAt) else null
        val lat = savedState.get<Double>(FIX_LAT)
        val lon = savedState.get<Double>(FIX_LON)
        val place = when {
            savedState.get<Boolean>(PLACE_ON) != true -> PlaceState.Off
            lat != null && lon != null -> PlaceState.Attached(
                LocationFix(lat, lon, savedState.get<Float>(FIX_ACCURACY)),
                savedState.get<Boolean>(PRECISE) ?: false,
            )
            photo == null -> PlaceState.Waiting
            else -> PlaceState.Failed("Getting the location was interrupted.")
        }
        return CaptureUiState(photo = photo, caption = savedState.get<String>(CAPTION).orEmpty(), place = place)
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 15_000L
        const val PENDING_URI = "pendingUri"
        const val PHOTO_URI = "photoUri"
        const val PHOTO_TAKEN_AT = "photoTakenAt"
        const val CAPTION = "caption"
        const val PLACE_ON = "placeOn"
        const val PRECISE = "precise"
        const val FIX_LAT = "fixLat"
        const val FIX_LON = "fixLon"
        const val FIX_ACCURACY = "fixAccuracy"
    }
}
