package com.familyconnect.app.ui.home.familymap

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_METERS = 6_371_000.0
private const val METERS_PER_KM = 1_000.0
private const val ROUND_TO_METERS = 10

internal fun straightLineMeters(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Double {
    val dLat = Math.toRadians(toLat - fromLat)
    val dLon = Math.toRadians(toLon - fromLon)
    val a = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(fromLat)) * cos(Math.toRadians(toLat)) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
}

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
