package com.familyconnect.app.model

import java.time.Instant

internal enum class Freshness { FRESH, STALE, UNKNOWN, SHARING_OFF, NOT_SHARING }

internal data class MemberPin(
    val userId: String,
    val displayName: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val receivedAt: Instant? = null,
    val freshness: Freshness = Freshness.UNKNOWN,
    val batteryPct: Int? = null,
) {
    val hasPosition: Boolean get() = latitude != null && longitude != null

    val isLowAccuracy: Boolean get() = accuracyMeters != null && accuracyMeters > LOW_ACCURACY_METERS

    val showsOnMap: Boolean get() = hasPosition && (freshness == Freshness.FRESH || freshness == Freshness.STALE)

    companion object {
        const val LOW_ACCURACY_METERS = 100f
    }
}
