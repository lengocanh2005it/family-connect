package com.familyconnect.app.ui.home.familymap

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import kotlin.math.roundToInt

private const val METERS_PER_KM = 1_000.0
private const val ROUND_TO_METERS = 10

internal fun formatDistance(meters: Double): UiText = when {
    meters < METERS_PER_KM -> {
        val rounded = if (meters < 100) meters.toInt() else (meters / ROUND_TO_METERS).toInt() * ROUND_TO_METERS
        UiText(R.string.distance_meters, rounded)
    }
    meters < 10 * METERS_PER_KM -> UiText(R.string.distance_kilometers, meters / METERS_PER_KM)
    else -> UiText(R.string.distance_kilometers_whole, (meters / METERS_PER_KM).toInt())
}

internal fun formatDuration(seconds: Double): UiText {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    if (seconds < 3600) return UiText(R.string.duration_minutes, minutes)
    val hours = minutes / 60
    val remainingMinutes = minutes % 60
    return if (remainingMinutes == 0) UiText(R.string.duration_hours, hours)
    else UiText(R.string.duration_hours_minutes, hours, remainingMinutes)
}
