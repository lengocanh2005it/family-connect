package com.familyconnect.app.model

import java.time.Duration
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

    /**
     * Never FRESH ("Live") once the last sample is older than [STALE_AFTER] (Section 6.4), whatever the
     * server said when the list was fetched: the device may have been offline since (#41).
     */
    fun freshAt(now: Instant): MemberPin =
        if (freshness == Freshness.FRESH && receivedAt != null && Duration.between(receivedAt, now) > STALE_AFTER) {
            copy(freshness = Freshness.STALE)
        } else {
            this
        }

    companion object {
        const val LOW_ACCURACY_METERS = 100f
        val STALE_AFTER: Duration = Duration.ofMinutes(2)
    }
}
