package com.familyconnect.app.core.location

import javax.inject.Inject
import javax.inject.Singleton

internal data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
)

internal fun interface LocationFixSource {
    suspend fun current(precise: Boolean): LocationFix
}

@Singleton
internal class FusedLocationFixSource @Inject constructor(
    private val fused: FusedLocationSource,
) : LocationFixSource {
    override suspend fun current(precise: Boolean): LocationFix {
        val location = fused.currentLocation(precise)
        return LocationFix(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
        )
    }
}
