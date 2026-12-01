package com.familyconnect.app.ui.settings.context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.device.BatteryReader
import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.ConnectivityMonitor
import com.familyconnect.app.core.device.LocationPermissionLevel
import com.familyconnect.app.core.device.LocationPermissionProvider
import com.familyconnect.app.core.device.LocationServicesMonitor
import com.familyconnect.app.core.location.LastFix
import com.familyconnect.app.core.location.LastFixStore
import com.familyconnect.app.core.location.UpdateInputs
import com.familyconnect.app.core.location.UpdatePolicy
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * F28 Context panel: live values read from the real components. Only this user's own device and share,
 * and latency rows without names or coordinates.
 */
@HiltViewModel
internal class ContextViewModel @Inject constructor(
    private val permission: LocationPermissionProvider,
    locationServices: LocationServicesMonitor,
    connectivity: ConnectivityMonitor,
    lastFix: LastFixStore,
    private val battery: BatteryReader,
    private val familyMap: FamilyMapRepository,
    private val policy: UpdatePolicy,
    private val clock: Clock,
) : ViewModel() {
    private val permissionLevel = MutableStateFlow(permission.current())
    private val server = MutableStateFlow<ServerLoad>(ServerLoad.Loading)
    private var serverJob: Job? = null

    // Ages and battery change without an event, so re-read them on a short tick.
    private val tick = flow {
        while (true) {
            emit(Unit)
            delay(TICK_MS)
        }
    }

    private val device = combine(connectivity.state, locationServices.enabled, permissionLevel, ::DeviceState)

    val state: StateFlow<ContextUiState> = combine(device, lastFix.fix, server, tick) { device, fix, server, _ ->
        ContextUiState.Content(snapshot(device, fix, server))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContextUiState.Loading)

    init {
        refreshServer()
    }

    /** Permission has no change callback: the screen calls this on resume. Also reloads the server view. */
    fun onResume() {
        permissionLevel.value = permission.current()
        refreshServer()
    }

    fun refreshServer() {
        serverJob?.cancel()
        if (server.value !is ServerLoad.Loaded) server.value = ServerLoad.Loading
        serverJob = viewModelScope.launch {
            server.value = try {
                ServerLoad.Loaded(familyMap.loadMembers(), loadedAt = clock.instant())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ServerLoad.Failed
            }
        }
    }

    private fun snapshot(device: DeviceState, fix: LastFix?, server: ServerLoad): ContextSnapshot {
        val now = clock.instant()
        val batteryPct = battery.levelPct()
        return ContextSnapshot(
            measuredAt = now,
            connectivity = device.connectivity,
            permission = device.permission,
            locationServicesOn = device.locationServicesOn,
            lastFixAccuracyMeters = fix?.accuracyMeters,
            lastFixAge = fix?.let { nonNegative(Duration.between(it.capturedAt, now)) },
            batteryPct = batteryPct,
            ownShare = server.ownShare(),
            // TODO(#189): once share start/stop (#189) merges, read the interval in effect from the active share
            // and show "no active share" when there is none, instead of asking the policy directly.
            update = policy.next(UpdateInputs(fix?.speedMps, batteryPct, fix?.accuracyMeters)),
            latency = (server as? ServerLoad.Loaded)?.latencyRows().orEmpty(),
        )
    }

    private data class DeviceState(
        val connectivity: Connectivity,
        val locationServicesOn: Boolean,
        val permission: LocationPermissionLevel,
    )

    private sealed interface ServerLoad {
        data object Loading : ServerLoad
        data object Failed : ServerLoad
        data class Loaded(val members: List<MemberPin>, val loadedAt: Instant) : ServerLoad
    }

    private fun ServerLoad.ownShare(): OwnShareState = when (this) {
        ServerLoad.Loading -> OwnShareState.Loading
        ServerLoad.Failed -> OwnShareState.Unavailable("Couldn't reach the server")
        is ServerLoad.Loaded -> members.firstOrNull { it.isSelf }
            ?.let { OwnShareState.Known(it.freshness, it.receivedAt, it.isLowAccuracy) }
            ?: OwnShareState.Unavailable("No family yet")
    }

    /** F28: only the user's own sample. Other members' samples never appear on this screen or in the log. */
    private fun ServerLoad.Loaded.latencyRows(): List<LatencyRow> {
        val self = members.firstOrNull { it.isSelf } ?: return emptyList()
        if (self.freshness == Freshness.SHARING_OFF) return emptyList()
        val captured = self.capturedAt ?: return emptyList()
        val received = self.receivedAt ?: return emptyList()
        return listOf(
            LatencyRow(MemberPin.SELF_LABEL, Duration.between(captured, received), nonNegative(Duration.between(received, loadedAt))),
        )
    }

    private fun nonNegative(duration: Duration): Duration = if (duration.isNegative) Duration.ZERO else duration

    private companion object {
        const val TICK_MS = 1_000L
    }
}
