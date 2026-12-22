package com.familyconnect.app.ui.home.familymap

import java.util.Locale
import kotlin.math.roundToInt

private const val METERS_PER_KM = 1_000.0
private const val ROUND_TO_METERS = 10

internal fun formatDistance(meters: Double): String = when {
    meters < METERS_PER_KM -> {
        val rounded = if (meters < 100) meters.toInt() else (meters / ROUND_TO_METERS).toInt() * ROUND_TO_METERS
        "$rounded m"
    }
    meters < 10 * METERS_PER_KM -> String.format(Locale.US, "%.1f km", meters / METERS_PER_KM)
    else -> "${(meters / METERS_PER_KM).toInt()} km"
}

internal fun formatDuration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    if (seconds < 3600) return "$minutes min"
    val hours = minutes / 60
    val remainingMinutes = minutes % 60
    return if (remainingMinutes == 0) "$hours h" else "$hours h $remainingMinutes min"
}
