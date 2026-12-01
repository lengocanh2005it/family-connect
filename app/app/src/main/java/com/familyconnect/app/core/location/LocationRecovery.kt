package com.familyconnect.app.core.location

import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.LocationPermissionLevel

/** Why location stopped or got worse while the user had it on (F04, Section 8 edge cases). */
internal enum class LocationRecovery {
    /** Permission revoked: stop collecting, offer the app's settings. */
    PERMISSION_REVOKED,

    /** Precise downgraded to approximate: keep going with coarse fixes, offer the app's settings. */
    APPROXIMATE_ONLY,

    /** System Location setting off: no new fix is possible, offer the location settings. */
    LOCATION_OFF,

    /** Airplane mode with no network: fixes may still work, but nothing reaches the family. */
    AIRPLANE_MODE,

    /** No network: fixes may still work, but nothing reaches the family. */
    OFFLINE,
}

/** What the location consumer must do for the current device context. */
internal sealed interface LocationAccess {
    /** Collection allowed with this granularity. [recovery] is a degraded-but-working hint, or null. */
    data class Collect(val precise: Boolean, val recovery: LocationRecovery?) : LocationAccess

    /** Collection must stop now; it may resume when the cause is fixed. */
    data class Stop(val recovery: LocationRecovery) : LocationAccess
}

/**
 * Pure decision, shared by the map and (later) the sharing session loop so both react the same way.
 * TODO(#189): the share flow from #189 should call this and use its stop path on [LocationAccess.Stop].
 * [wantedPrecise] is whether the user had precise location when they turned location on.
 * Permission problems come first, then the Location setting, then the network.
 */
internal fun locationAccess(
    permission: LocationPermissionLevel,
    locationServicesOn: Boolean,
    connectivity: Connectivity,
    wantedPrecise: Boolean,
): LocationAccess = when {
    permission == LocationPermissionLevel.DENIED -> LocationAccess.Stop(LocationRecovery.PERMISSION_REVOKED)
    !locationServicesOn -> LocationAccess.Stop(LocationRecovery.LOCATION_OFF)
    else -> {
        val precise = permission == LocationPermissionLevel.PRECISE
        LocationAccess.Collect(
            precise = precise,
            recovery = when {
                wantedPrecise && !precise -> LocationRecovery.APPROXIMATE_ONLY
                !connectivity.online && connectivity.airplaneMode -> LocationRecovery.AIRPLANE_MODE
                !connectivity.online -> LocationRecovery.OFFLINE
                else -> null
            },
        )
    }
}
