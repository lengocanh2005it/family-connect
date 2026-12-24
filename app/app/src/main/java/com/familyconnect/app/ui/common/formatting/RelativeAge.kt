package com.familyconnect.app.ui.common.formatting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay

internal fun formatAge(then: Instant, now: Instant): UiText {
    val age = Duration.between(then, now)
    return when {
        age < Duration.ofMinutes(1) -> UiText(R.string.time_just_now)
        age < Duration.ofHours(1) -> UiText(R.string.time_minutes_ago, age.toMinutes())
        age < Duration.ofDays(1) -> UiText(R.string.time_hours_ago, age.toHours())
        else -> UiText(R.string.time_days_ago, age.toDays())
    }
}

internal val LocalNow = compositionLocalOf { Instant.now() }

@Composable
internal fun rememberTickingNow(intervalMs: Long = AGE_TICK_MS): Instant {
    val now by produceState(Instant.now(), intervalMs) {
        while (true) {
            delay(intervalMs)
            value = Instant.now()
        }
    }
    return now
}

internal const val AGE_TICK_MS = 30_000L
