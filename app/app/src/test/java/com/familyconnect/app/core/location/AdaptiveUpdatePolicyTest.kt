package com.familyconnect.app.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveUpdatePolicyTest {
    private val policy: UpdatePolicy = AdaptiveUpdatePolicy()

    @Test fun lowBatteryTakesPriorityOverMovement() {
        assertDecision(UpdateContext(5f, 14, 10f), 90_000L, "LOW_BATTERY")
    }

    @Test fun fifteenPercentAllowsFastUpdatesAboveTheMovingThreshold() {
        assertDecision(UpdateContext(1.5f, 15, 10f), 30_000L, "DEFAULT")
        assertDecision(UpdateContext(1.5001f, 15, 10f), 15_000L, "MOVING")
    }

    @Test fun stationaryIncludesSmallSpeedJitterThroughHalfAMeterPerSecond() {
        assertDecision(UpdateContext(0f, 80, null), 90_000L, "STATIONARY")
        assertDecision(UpdateContext(0.5f, 80, 200f), 90_000L, "STATIONARY")
        assertDecision(UpdateContext(0.5001f, 80, 10f), 30_000L, "DEFAULT")
    }

    @Test fun fastUpdatesRequireAccuracyOfOneHundredMetersOrBetter() {
        assertDecision(UpdateContext(12f, 80, 100f), 15_000L, "MOVING")
        for (accuracy in listOf(100.01f, 300f, null, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertDecision(UpdateContext(12f, 80, accuracy), 30_000L, "POOR_ACCURACY_FALLBACK")
        }
        assertDecision(UpdateContext(12f, 14, 300f), 90_000L, "LOW_BATTERY")
    }

    @Test fun missingOrInvalidSpeedUsesDefaultUnlessBatteryIsLow() {
        for (speed in listOf(null, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertDecision(UpdateContext(speed, 80, 300f), 30_000L, "DEFAULT")
            assertDecision(UpdateContext(speed, 14, null), 90_000L, "LOW_BATTERY")
        }
        assertDecision(UpdateContext(), 30_000L, "DEFAULT")
    }

    @Test fun missingOrInvalidBatteryCannotQualifyForFastUpdates() {
        for (battery in listOf(null, -1, 101)) {
            assertDecision(UpdateContext(12f, battery, 10f), 30_000L, "DEFAULT")
        }
    }

    @Test fun intervalIsCappedAtNinetySecondsAcrossInputCombinations() {
        val speeds = listOf(null, -1f, 0f, 0.5f, 0.5001f, 1.5f, 1.5001f, Float.MAX_VALUE, Float.NaN)
        val batteries = listOf(null, -1, 0, 14, 15, 100, 101)
        val accuracies = listOf(null, -1f, 0f, 100f, 100.01f, Float.MAX_VALUE, Float.NaN)

        for (speed in speeds) {
            for (battery in batteries) {
                for (accuracy in accuracies) {
                    val context = UpdateContext(speed, battery, accuracy)
                    val interval = policy.next(context).interval.toMillis()
                    assertTrue("$context gave $interval ms", interval in 1..90_000L)
                }
            }
        }
    }

    private fun assertDecision(context: UpdateContext, intervalMs: Long, reason: String) {
        val decision = policy.next(context)
        assertEquals(context.toString(), intervalMs, decision.interval.toMillis())
        assertEquals(context.toString(), reason, decision.reason)
    }
}
