package com.familyconnect.app.core.lifecycle

import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One stretch of time the app spent in the background, from leaving to coming back. */
internal data class BackgroundGap(val from: Instant, val until: Instant) {
    val length: Duration get() = Duration.between(from, until)
}

/**
 * F07: remembers the last time the app was in the background, so the map can say plainly that
 * location updates paused meanwhile. `MainActivity` reports start and stop; it is the only activity.
 */
@Singleton
internal class AppForegroundTracker @Inject constructor(private val clock: Clock) {
    private var leftAt: Instant? = null
    private val _lastGap = MutableStateFlow<BackgroundGap?>(null)

    /** The most recent finished background stretch, or null once it was dismissed. */
    val lastGap: StateFlow<BackgroundGap?> = _lastGap.asStateFlow()

    fun onBackground() {
        leftAt = clock.instant()
    }

    fun onForeground() {
        val from = leftAt ?: return
        leftAt = null
        _lastGap.value = BackgroundGap(from, clock.instant())
    }

    fun dismiss() {
        _lastGap.value = null
    }
}
