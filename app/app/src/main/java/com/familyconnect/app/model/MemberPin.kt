package com.familyconnect.app.model

import java.time.Instant

internal enum class Freshness { FRESH, STALE, UNKNOWN, SHARING_OFF, NOT_SHARING }

/**
 * One family member on the map. [freshness] and [isLowAccuracy] come from the server
 * (`freshness`, `accuracyLow`); the app never recomputes them. [isSelf] marks the signed-in user.
 */
internal data class MemberPin(
    val userId: String,
    val displayName: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val receivedAt: Instant? = null,
    val freshness: Freshness = Freshness.UNKNOWN,
    val batteryPct: Int? = null,
    val isLowAccuracy: Boolean = false,
    val isSelf: Boolean = false,
    /** The sender's clock; used only for latency measurement (F28), never for freshness. */
    val capturedAt: Instant? = null,
) {
    val hasPosition: Boolean get() = latitude != null && longitude != null

    val showsOnMap: Boolean get() = hasPosition && (freshness == Freshness.FRESH || freshness == Freshness.STALE)

    /** Name shown in lists and cards: "You" for the signed-in user. */
    val label: String get() = if (isSelf) SELF_LABEL else displayName

    companion object {
        const val SELF_LABEL = "You"
    }
}
