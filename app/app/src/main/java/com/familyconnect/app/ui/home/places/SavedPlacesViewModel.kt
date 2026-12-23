package com.familyconnect.app.ui.home.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.location.PlaceInput
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.PlacesRepository
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface PlacesState {
    data object Loading : PlacesState
    data object Empty : PlacesState
    data class Content(val places: List<SavedPlace>) : PlacesState
    data class Error(val message: UiText, val places: List<SavedPlace>) : PlacesState
}

@HiltViewModel
internal class SavedPlacesViewModel(
    private val repository: PlacesRepository,
    handle: SavedStateHandle,
    private val profileId: () -> String?,
) : ViewModel() {
    @Inject constructor(repository: PlacesRepository, handle: SavedStateHandle, session: AuthSession) :
        this(repository, handle, { session.current()?.userId() })

    private val familyId = checkNotNull(handle.get<String>("familyId"))
    private val _state = MutableStateFlow<PlacesState>(PlacesState.Loading)
    val state = _state.asStateFlow()
    private var places = emptyList<SavedPlace>()
    private var busy = false

    init { load() }

    fun canDelete(place: SavedPlace) = place.createdBy == profileId()

    fun load() = change(UiText(R.string.places_error_load)) { repository.places(familyId) }

    fun save(name: String, lat: Double, lon: Double, visibility: PlaceVisibility, radius: Int): Boolean {
        if (busy) return false
        val trimmed = name.trim()
        if (trimmed.codePointCount(0, trimmed.length) !in 1..100 ||
            lat !in -90.0..90.0 || lon !in -180.0..180.0 || radius !in 1..10000
        ) return false

        val input = PlaceInput(trimmed, lat, lon, radius, visibility)
        // Creation has no idempotency key. After failure, reload to reconcile before resubmission.
        change(UiText(R.string.places_error_save)) {
            when (val result = repository.create(familyId, input)) {
                is ApiResult.Success -> ApiResult.Success(listOf(result.value) + places)
                is ApiResult.Failure -> result
            }
        }
        return true
    }

    fun delete(place: SavedPlace) {
        if (places.none { it == place } || !canDelete(place)) return
        change(UiText(R.string.places_error_delete)) {
            when (val result = repository.delete(familyId, place.id)) {
                is ApiResult.Success -> ApiResult.Success(places.filterNot { it.id == place.id })
                is ApiResult.Failure -> result
            }
        }
    }

    fun retry() {
        if (_state.value is PlacesState.Error) load()
    }

    private fun change(
        message: UiText,
        request: suspend () -> ApiResult<List<SavedPlace>>,
    ) {
        if (busy) return
        busy = true
        _state.value = PlacesState.Loading
        viewModelScope.launch {
            when (val result = request()) {
                is ApiResult.Success -> {
                    places = result.value
                    _state.value = if (places.isEmpty()) PlacesState.Empty else PlacesState.Content(places)
                }
                is ApiResult.Failure -> {
                    val error = result.error as? ApiError.Unexpected
                    if (error?.status == 404 || result.error == ApiError.Unauthorized) places = emptyList()
                    val detail = if (error?.status == 409) UiText(R.string.places_error_conflict) else message
                    _state.value = PlacesState.Error(detail, places)
                }
            }
            busy = false
        }
    }
}
