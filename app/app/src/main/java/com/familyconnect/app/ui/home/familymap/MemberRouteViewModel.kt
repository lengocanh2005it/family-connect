package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.straightLineMeters
import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.model.Route
import com.familyconnect.app.repository.routerepository.RouteRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface MemberRouteUiState {
    data object Idle : MemberRouteUiState
    data class Loading(val straightMeters: Double) : MemberRouteUiState
    data class Ready(val route: Route) : MemberRouteUiState
    data class Unavailable(val straightMeters: Double) : MemberRouteUiState
}

@HiltViewModel
internal class MemberRouteViewModel @Inject constructor(private val repository: RouteRepository) : ViewModel() {
    private val _state = MutableStateFlow<MemberRouteUiState>(MemberRouteUiState.Idle)
    val state = _state.asStateFlow()
    private var routeJob: Job? = null
    private var lastMemberId: String? = null
    private var lastFrom: GeoPoint? = null
    private var lastTo: GeoPoint? = null

    fun update(memberId: String, from: GeoPoint, to: GeoPoint) {
        val straight = distance(from, to)
        val previousFrom = lastFrom
        val previousTo = lastTo
        if (memberId == lastMemberId && previousFrom != null && previousTo != null &&
            distance(previousFrom, from) <= REFETCH_THRESHOLD_METERS &&
            distance(previousTo, to) <= REFETCH_THRESHOLD_METERS
        ) {
            if (_state.value is MemberRouteUiState.Unavailable) {
                _state.value = (_state.value as MemberRouteUiState.Unavailable).copy(straightMeters = straight)
            }
            return
        }
        routeJob?.cancel()
        lastMemberId = memberId
        lastFrom = from
        lastTo = to
        _state.value = MemberRouteUiState.Loading(straight)
        routeJob = viewModelScope.launch {
            _state.value = try {
                MemberRouteUiState.Ready(repository.drivingRoute(from, to))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                MemberRouteUiState.Unavailable(straight)
            }
        }
    }

    fun clear() {
        routeJob?.cancel()
        routeJob = null
        lastMemberId = null
        lastFrom = null
        lastTo = null
        _state.value = MemberRouteUiState.Idle
    }

    private fun distance(from: GeoPoint, to: GeoPoint): Double =
        straightLineMeters(from.latitude, from.longitude, to.latitude, to.longitude)

    private companion object {
        const val REFETCH_THRESHOLD_METERS = 50.0
    }
}
