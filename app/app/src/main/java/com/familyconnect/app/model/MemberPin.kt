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
    val accuracyLowFlag: Boolean = false,
    val quickStatus: QuickStatus? = null,
) {
    val hasPosition: Boolean get() = latitude != null && longitude != null

    val isLowAccuracy: Boolean get() =
        accuracyMeters != null && (accuracyLowFlag || accuracyMeters > LOW_ACCURACY_METERS)

    val showsOnMap: Boolean get() = hasPosition && (freshness == Freshness.FRESH || freshness == Freshness.STALE)

    fun freshnessAt(now: Instant): Freshness {
        if (freshness != Freshness.FRESH) return freshness
        val received = receivedAt ?: return freshness
        return if (Duration.between(received, now) > FRESH_WINDOW) Freshness.STALE else Freshness.FRESH
    }

    fun at(now: Instant): MemberPin = freshnessAt(now).let { if (it == freshness) this else copy(freshness = it) }

    companion object {
        const val LOW_ACCURACY_METERS = 100f

        val FRESH_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
