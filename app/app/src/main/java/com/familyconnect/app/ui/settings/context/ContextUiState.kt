package com.familyconnect.app.ui.settings.context

import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.LocationPermissionLevel
import com.familyconnect.app.core.location.UpdateDecision
import com.familyconnect.app.model.Freshness
import java.time.Duration
import java.time.Instant

/** The user's own share as the server reports it in `GET /families/:id/locations`. */
internal sealed interface OwnShareState {
    data object Loading : OwnShareState
    data class Unavailable(val message: String) : OwnShareState
    data class Known(val freshness: Freshness, val receivedAt: Instant?, val accuracyLow: Boolean) : OwnShareState
}

/** The user's own sample only (F28): capture (own clock) to server receive, then server receive to this phone loading it. */
internal data class LatencyRow(val label: String, val captureToReceive: Duration, val receiveToRender: Duration)

internal data class ContextSnapshot(
    val measuredAt: Instant,
    val connectivity: Connectivity,
    val permission: LocationPermissionLevel,
    val locationServicesOn: Boolean,
    val lastFixAccuracyMeters: Float?,
    val lastFixAge: Duration?,
    val batteryPct: Int?,
    val ownShare: OwnShareState,
    val update: UpdateDecision,
    val latency: List<LatencyRow>,
)

internal sealed interface ContextUiState {
    data object Loading : ContextUiState
    data class Content(val snapshot: ContextSnapshot) : ContextUiState
}
