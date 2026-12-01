package com.familyconnect.app.ui.home.share

import java.time.Duration
import java.time.Instant

/** F07: "12 min left" for the Stop bar. Rounds up, so the bar never says 0 while the share still runs. */
internal fun timeLeftText(expiresAt: Instant, now: Instant): String {
    val left = Duration.between(now, expiresAt)
    if (left <= Duration.ZERO) return "Ending now"
    if (left < Duration.ofMinutes(1)) return "Less than a minute left"
    val minutes = (left.toMillis() + 59_999) / 60_000
    return "${durationText(Duration.ofMinutes(minutes))} left"
}

/** F07 background banner: says how long updates were paused, never that they continued. */
internal fun pausedText(pausedFor: Duration): String =
    "Location updates paused for ${durationText(pausedFor)} while FamilyConnect was in the background. Sending again now."

/** "under a minute", "4 min", "1 h", "1 h 5 min". Rounds down to whole minutes. */
internal fun durationText(duration: Duration): String {
    val minutes = duration.toMinutes()
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        minutes < 1 -> "under a minute"
        hours == 0L -> "$minutes min"
        rest == 0L -> "$hours h"
        else -> "$hours h $rest min"
    }
}
