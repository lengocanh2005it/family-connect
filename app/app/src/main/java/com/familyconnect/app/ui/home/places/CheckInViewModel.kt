package com.familyconnect.app.ui.home.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.location.CheckInEvent
import com.familyconnect.app.api.location.CheckInInput
import com.familyconnect.app.api.location.CheckInType
import com.familyconnect.app.api.location.PlacesRepository
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class CheckInData(
    val places: List<SavedPlace>,
    val names: Map<String, String>,
    val events: List<CheckInEvent>,
    val nextCursor: String?,
)

internal sealed interface CheckInState {
    val data: CheckInData?
    data class Loading(override val data: CheckInData?) : CheckInState
    data class Empty(override val data: CheckInData) : CheckInState
    data class Content(override val data: CheckInData) : CheckInState
    data class Error(
        override val data: CheckInData?,
        val message: UiText,
        val awaitingSubmission: Boolean = false,
    ) : CheckInState
}

@HiltViewModel
internal class CheckInViewModel(
    private val repository: PlacesRepository,
    handle: SavedStateHandle,
    private val memberNames: suspend (String) -> Map<String, String>,
    private val fixSource: LocationFixSource,
) : ViewModel() {
    @Inject constructor(
        repository: PlacesRepository,
        handle: SavedStateHandle,
        families: FamilyRepository,
        fixSource: LocationFixSource,
    ) : this(repository, handle, { familyId ->
        when (val result = families.members(familyId, refresh = true)) {
            is ApiResult.Success -> result.value.associate { it.userId to it.displayName }
            is ApiResult.Failure -> emptyMap()
        }
    }, fixSource)

    private val familyId = checkNotNull(handle.get<String>("familyId"))
    private val _state = MutableStateFlow<CheckInState>(CheckInState.Loading(null))
    val state = _state.asStateFlow()
    private var data: CheckInData? = null
    private var busy = false
    private var pending: CheckInInput? = null
    private var retryAction: () -> Unit = ::refresh

    init { refresh() }

    fun refresh() {
        if (pending != null) return
        runOperation {
            coroutineScope {
                val places = async { repository.places(familyId) }
                val timeline = async { repository.timeline(familyId, null) }
                val names = async { memberNames(familyId) }
                val placeResult = places.await()
                val pageResult = timeline.await()
                if (placeResult is ApiResult.Success && pageResult is ApiResult.Success) {
                    val page = pageResult.value
                    publish(CheckInData(placeResult.value, names.await(), page.items, page.nextCursor))
                } else {
                    val error = (placeResult as? ApiResult.Failure ?: pageResult as ApiResult.Failure).error
                    fail(error, UiText(R.string.checkin_load_error), ::refresh)
                }
            }
        }
    }

    fun loadMore() {
        val current = data ?: return
        val cursor = current.nextCursor ?: return
        if (pending != null) return
        runOperation {
            when (val result = repository.timeline(familyId, cursor)) {
                is ApiResult.Success -> publish(current.copy(
                    events = (current.events + result.value.items).distinctBy { it.id },
                    nextCursor = result.value.nextCursor,
                ))
                is ApiResult.Failure -> fail(result.error, UiText(R.string.checkin_load_more_error), ::loadMore)
            }
        }
    }

    fun submit(placeId: String, type: CheckInType, precise: Boolean?) {
        if (pending != null || data?.places?.none { it.id == placeId } != false) return
        runOperation {
            val requestId = UUID.randomUUID().toString()
            val fix = precise?.let {
                withTimeoutOrNull(7_000) {
                    try {
                        fixSource.current(it)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val input = CheckInInput(
                placeId = placeId,
                requestId = requestId,
                type = type,
                lat = fix?.latitude,
                lon = fix?.longitude,
                accuracy = fix?.accuracyMeters?.toDouble(),
            )
            send(input)
        }
    }

    fun retry() {
        if (_state.value is CheckInState.Error) retryAction()
    }

    /** Adds check-ins sent outside this screen's own requests (Arrived) to the timeline, without a reload. */
    fun include(events: List<CheckInEvent>) {
        val current = data ?: return
        val added = events.filter { event -> current.events.none { it.id == event.id } }
        if (added.isEmpty()) return
        val updated = current.copy(events = (added + current.events).sortedByDescending { it.createdAt })
        data = updated
        _state.value = when (val state = _state.value) {
            is CheckInState.Loading -> state.copy(data = updated)
            is CheckInState.Error -> state.copy(data = updated)
            else -> CheckInState.Content(updated)
        }
    }

    private suspend fun send(input: CheckInInput) {
        when (val result = repository.checkIn(familyId, input)) {
            is ApiResult.Success -> {
                pending = null
                val current = checkNotNull(data)
                publish(current.copy(events = (listOf(result.value) + current.events).distinctBy { it.id }))
            }
            is ApiResult.Failure -> {
                val status = (result.error as? ApiError.Unexpected)?.status
                val retryable = result.error == ApiError.Network ||
                    (result.error is ApiError.Unexpected && (status == null || status == 408 || status == 429 || status >= 500))
                if (retryable) {
                    pending = input
                    fail(result.error, UiText(R.string.checkin_retry_same_action)) {
                        runOperation { send(input) }
                    }
                } else {
                    pending = null
                    fail(result.error, UiText(R.string.checkin_rejected), ::refresh)
                }
            }
        }
    }

    private fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        _state.value = CheckInState.Loading(data)
        viewModelScope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }

    private fun publish(value: CheckInData) {
        data = value
        _state.value = if (value.events.isEmpty()) CheckInState.Empty(value) else CheckInState.Content(value)
    }

    private fun fail(error: ApiError, message: UiText, retry: () -> Unit) {
        val accessChanged = (error as? ApiError.Unexpected)?.status == 404 || error == ApiError.Unauthorized
        if (accessChanged) data = null
        retryAction = if (accessChanged) ::refresh else retry
        _state.value = CheckInState.Error(data, message, awaitingSubmission = pending != null)
    }
}
