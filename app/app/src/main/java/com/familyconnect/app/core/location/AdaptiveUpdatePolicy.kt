package com.familyconnect.app.core.location

import java.time.Duration
import javax.inject.Inject

internal class AdaptiveUpdatePolicy @Inject constructor() : UpdatePolicy {
    override fun next(context: UpdateContext): UpdateDecision {
        val (speed, battery, accuracy) = context
        return when {
            battery in 0 until LOW_BATTERY_THRESHOLD_PCT -> LOW_BATTERY
            speed == null || !speed.isFinite() || speed < 0f -> DEFAULT
            speed <= STATIONARY_THRESHOLD_MPS -> STATIONARY
            speed <= MOVING_THRESHOLD_MPS -> DEFAULT
            accuracy == null || accuracy !in 0f..TRUSTED_ACCURACY_METERS -> POOR_ACCURACY_FALLBACK
            battery in LOW_BATTERY_THRESHOLD_PCT..100 -> MOVING
            else -> DEFAULT
        }
    }

    private companion object {
        const val LOW_BATTERY_THRESHOLD_PCT = 15
        const val STATIONARY_THRESHOLD_MPS = 0.5f
        const val MOVING_THRESHOLD_MPS = 1.5f
        const val TRUSTED_ACCURACY_METERS = 100f

        val LOW_BATTERY = UpdateDecision(Duration.ofSeconds(90), "LOW_BATTERY")
        val STATIONARY = UpdateDecision(Duration.ofSeconds(90), "STATIONARY")
        val MOVING = UpdateDecision(Duration.ofSeconds(15), "MOVING")
        val POOR_ACCURACY_FALLBACK = UpdateDecision(Duration.ofSeconds(30), "POOR_ACCURACY_FALLBACK")
        val DEFAULT = UpdateDecision(Duration.ofSeconds(30), "DEFAULT")
    }
}
