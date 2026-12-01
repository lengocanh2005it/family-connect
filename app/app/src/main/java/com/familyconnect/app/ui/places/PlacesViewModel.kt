package com.familyconnect.app.ui.places

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.PlaceVisibility
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.placesrepository.PlaceDraft
import com.familyconnect.app.repository.placesrepository.PlacesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The add/edit form. Coordinates stay text until saved. [requestId] is reused when a create is retried. */
internal data class PlaceEditor(
    val placeId: String? = null,
    val name: String = "",
    val lat: String = "",
    val lon: String = "",
    val visibility: String = PlaceVisibility.PRIVATE,
    val requestId: String = UUID.randomUUID().toString(),
    val saving: Boolean = false,
    val error: String? = null,
)

/** A check-in or check-out that did not reach the server; a retry reuses its [requestId]. */
internal data class PendingCheckin(val placeId: String, val type: String, val requestId: String)

internal sealed interface PlacesUiState {
    data object Loading : PlacesUiState
    data object NoFamily : PlacesUiState
    data class Failed(val error: ApiError) : PlacesUiState
    data class Ready(
        val context: FamilyContext,
        val places: List<SavedPlaceResponse>,
        val editor: PlaceEditor? = null,
        /** The place a check-in or check-out is being sent for. */
        val sending: String? = null,
        val failed: PendingCheckin? = null,
        /** My last recorded check-in, shown with its MANUAL and VERIFIED/UNVERIFIED labels. */
        val last: CheckinResponse? = null,
    ) : PlacesUiState
}

/** Saved places (F08) and manual check-in/check-out at them (F09). */
@HiltViewModel
internal class PlacesViewModel @Inject constructor(private val repository: PlacesRepository) : ViewModel() {
    private val _state = MutableStateFlow<PlacesUiState>(PlacesUiState.Loading)
    val state = _state.asStateFlow()
    private val noticeChannel = Channel<String>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()

    init { load() }

    fun load() {
        _state.value = PlacesUiState.Loading
        viewModelScope.launch {
            val context = when (val result = repository.context()) {
                is ApiResult.Failure -> return@launch run { _state.value = PlacesUiState.Failed(result.error) }
                is ApiResult.Success -> result.value ?: return@launch run { _state.value = PlacesUiState.NoFamily }
            }
            _state.value = when (val places = repository.places(context.familyId)) {
                is ApiResult.Failure -> PlacesUiState.Failed(places.error)
                is ApiResult.Success -> PlacesUiState.Ready(context, places.value)
            }
        }
    }

    fun newPlace() = updateReady { it.copy(editor = PlaceEditor()) }

    fun editPlace(placeId: String) = updateReady { ready ->
        val place = ready.places.firstOrNull { it.id == placeId } ?: return@updateReady ready
        ready.copy(editor = PlaceEditor(place.id, place.name, place.lat.toString(), place.lon.toString(), place.visibility))
    }

    fun updateEditor(transform: (PlaceEditor) -> PlaceEditor) =
        updateReady { ready -> ready.editor?.let { ready.copy(editor = transform(it).copy(error = null)) } ?: ready }

    fun closeEditor() = updateReady { it.copy(editor = null) }

    /** Fills the editor with the current fix, if location is allowed. Optional: places need no GPS. */
    fun useCurrentLocation() {
        viewModelScope.launch {
            val fix = repository.currentFix() ?: return@launch noticeChannel.send("Location is not available. Type the coordinates instead.")
            updateEditor { it.copy(lat = fix.lat.toString(), lon = fix.lon.toString()) }
        }
    }

    fun save() {
        val ready = _state.value as? PlacesUiState.Ready ?: return
        val editor = ready.editor ?: return
        if (editor.saving) return
        val draft = editor.validDraft() ?: return updateReady {
            it.copy(editor = editor.copy(error = "Enter a name (1–60 characters), a latitude (−90 to 90) and a longitude (−180 to 180)."))
        }
        updateReady { it.copy(editor = editor.copy(saving = true)) }
        viewModelScope.launch {
            val familyId = ready.context.familyId
            val result = editor.placeId?.let { repository.updatePlace(familyId, it, draft) }
                ?: repository.createPlace(familyId, editor.requestId, draft)
            updateReady { shown ->
                when (result) {
                    is ApiResult.Success -> shown.copy(editor = null, places = listOf(result.value) + shown.places.filterNot { it.id == result.value.id })
                    is ApiResult.Failure -> shown.copy(editor = shown.editor?.copy(saving = false, error = result.error.placeMessage()))
                }
            }
        }
    }

    /** Removes my place at once and puts it back if the server refuses. A 404 means it is already gone. */
    fun deletePlace(placeId: String) {
        val ready = _state.value as? PlacesUiState.Ready ?: return
        val index = ready.places.indexOfFirst { it.id == placeId }.takeIf { it >= 0 } ?: return
        val place = ready.places[index]
        updateReady { shown -> shown.copy(places = shown.places.filterNot { it.id == placeId }) }
        viewModelScope.launch {
            val result = repository.deletePlace(ready.context.familyId, placeId)
            if (result is ApiResult.Failure && !result.error.isNotFound) {
                updateReady { shown -> shown.copy(places = shown.places.toMutableList().apply { add(index.coerceAtMost(size), place) }) }
                noticeChannel.send("Could not delete ${place.name}.")
            }
        }
    }

    /** A manual check-in or check-out (F09). Sends the current fix only if location is already allowed. */
    fun checkin(placeId: String, type: String) = send(PendingCheckin(placeId, type, UUID.randomUUID().toString()))

    /** Retries the failed check-in with its first requestId, so it is recorded at most once. */
    fun retryCheckin() {
        (_state.value as? PlacesUiState.Ready)?.failed?.let(::send)
    }

    private fun send(pending: PendingCheckin) {
        val ready = _state.value as? PlacesUiState.Ready ?: return
        if (ready.sending != null) return
        updateReady { it.copy(sending = pending.placeId, failed = null) }
        viewModelScope.launch {
            val fix = repository.currentFix()
            val result = repository.checkin(ready.context.familyId, pending.requestId, pending.placeId, pending.type, fix)
            updateReady { shown ->
                when (result) {
                    is ApiResult.Success -> shown.copy(sending = null, last = result.value)
                    is ApiResult.Failure -> shown.copy(sending = null, failed = pending.takeIf { result.error == ApiError.Network })
                }
            }
            if (result is ApiResult.Failure) noticeChannel.send(result.error.checkinMessage())
        }
    }

    private inline fun updateReady(crossinline transform: (PlacesUiState.Ready) -> PlacesUiState.Ready) =
        _state.update { (it as? PlacesUiState.Ready)?.let(transform) ?: it }

    companion object {
        const val MAX_NAME = 60
    }
}

private fun PlaceEditor.validDraft(): PlaceDraft? {
    val trimmed = name.trim()
    val latitude = lat.trim().toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val longitude = lon.trim().toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
    if (trimmed.isEmpty() || trimmed.length > PlacesViewModel.MAX_NAME || latitude == null || longitude == null) return null
    return PlaceDraft(trimmed, latitude, longitude, visibility)
}

private val ApiError.code get() = (this as? ApiError.Unexpected)?.code
private val ApiError.isNotFound get() = this is ApiError.Unexpected && status == 404

private fun ApiError.placeMessage() = when {
    code == "PLACE_NAME_TAKEN" -> "You already have a place with this name."
    code == "FORBIDDEN" -> "Only the member who saved this place can change it."
    this == ApiError.Network -> "Not saved: no connection. Try again."
    else -> "Not saved. Try again."
}

private fun ApiError.checkinMessage() = when {
    code == "ALREADY_CHECKED_IN" -> "You are already checked in here."
    code == "NOT_CHECKED_IN" -> "You are not checked in here."
    isNotFound -> "This place is not available any more."
    this == ApiError.Network -> "Not sent: no connection. Tap Retry."
    else -> "Not sent. Try again."
}
