package com.familyconnect.app.ui.common.formatting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay

internal fun formatAge(then: Instant, now: Instant): String {
    val age = Duration.between(then, now)
    return when {
        age < Duration.ofMinutes(1) -> "just now"
        age < Duration.ofHours(1) -> "${age.toMinutes()} min ago"
        age < Duration.ofDays(1) -> "${age.toHours()} h ago"
        else -> "${age.toDays()} d ago"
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
