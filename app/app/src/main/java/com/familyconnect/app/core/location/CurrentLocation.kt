package com.familyconnect.app.core.location

import java.time.Instant
import javax.inject.Inject

/** One position fix: where the device was and when. */
internal data class LocationFix(val lat: Double, val lon: Double, val accuracyMeters: Double, val capturedAt: Instant)

/**
 * Takes one fresh fix in the foreground. The caller must hold a location permission. Throws when no
 * fix comes back. Never starts continuous tracking.
 */
internal fun interface CurrentLocation {
    suspend fun fix(precise: Boolean): LocationFix
}

/** [CurrentLocation] through the fused provider. */
internal class FusedCurrentLocation @Inject constructor(private val source: FusedLocationSource) : CurrentLocation {
    override suspend fun fix(precise: Boolean): LocationFix {
        val location = source.currentLocation(precise)
        return LocationFix(location.latitude, location.longitude, location.accuracy.toDouble(), Instant.ofEpochMilli(location.time))
    }
}
