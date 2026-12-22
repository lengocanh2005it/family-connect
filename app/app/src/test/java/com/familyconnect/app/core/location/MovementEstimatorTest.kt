package com.familyconnect.app.core.location

import java.util.Random
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementEstimatorTest {
    private val earthRadiusM = 6371008.8
    private val originLat = 10.0
    private val originLon = 106.0
    private var nowMs = 0L
    private fun estimator() = MovementEstimator { nowMs }
    private fun obs(elapsedMs: Long, eastM: Double, northM: Double, accuracyM: Float? = 5f, speedMps: Float? = null) = MovementObservation(
        elapsedMs, originLat + Math.toDegrees(northM / earthRadiusM),
        originLon + Math.toDegrees(eastM / (earthRadiusM * cos(Math.toRadians(originLat)))), accuracyM, speedMps,
    )
    private fun walkEast(tMs: Long, speedMps: Double, osSpeed: Float? = null) =
        obs(tMs, speedMps * tMs / 1000.0, 0.0, speedMps = osSpeed)
    private fun walkToMoving(estimator: MovementEstimator, speedMps: Double = 1.4, osSpeed: Float? = speedMps.toFloat()): MovementReading {
        var reading = estimator.reading()
        for (i in 0..4) reading = estimator.observe(walkEast(i * 5000L, speedMps, osSpeed))
        return reading
    }
    private fun assertReading(reading: MovementReading, state: MovementState, reason: MovementReason, lastObservationMs: Long?) {
        assertEquals(state, reading.state); assertEquals(reason, reading.reason); assertEquals(lastObservationMs, reading.lastObservationMs)
    }

    @Test fun walkingAtOnePointFourMetresPerSecondEntersMovingWithinTwentySeconds() {
        val estimator = estimator()
        var movingAt: Long? = null
        for (i in 0..4) {
            val t = i * 5000L
            val reading = estimator.observe(walkEast(t, 1.4, 1.4f))
            if (t < 10_000L) assertEquals(MovementState.UNKNOWN, reading.state)
            if (reading.state == MovementState.MOVING && movingAt == null) {
                movingAt = t; assertEquals(MovementReason.SPEED_ABOVE_ENTER, reading.reason)
            }
        }
        assertNotNull(movingAt)
        assertTrue("entered MOVING at $movingAt", movingAt!! in 10_000L..20_000L)
        assertReading(estimator.reading(), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
    }

    @Test fun stationaryThenFifteenMetresPerSecondDriveEntersMovingWithoutOutliers() {
        assertStationaryThenDrive(15.0)
    }

    @Test fun stationaryThenThirtyMetresPerSecondDriveEntersMovingWithoutOutliers() {
        assertStationaryThenDrive(30.0)
    }

    private fun assertStationaryThenDrive(speedMps: Double) {
        val estimator = estimator()
        var sawOutliers = false
        var last = estimator.reading()
        for (i in 0..12) {
            last = estimator.observe(obs(i * 5000L, 0.0, 0.0, 5f, 0f))
            if (last.reason == MovementReason.OUTLIERS) sawOutliers = true
        }
        assertReading(last, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 60_000L)
        var movingAt: Long? = null
        for (t in 65_000L..85_000L step 5000L) {
            val reading = estimator.observe(obs(t, speedMps * (t - 60_000L) / 1000.0, 0.0, 5f, speedMps.toFloat()))
            if (reading.reason == MovementReason.OUTLIERS) sawOutliers = true
            if (reading.state == MovementState.MOVING && movingAt == null) movingAt = t
        }
        assertTrue("saw OUTLIERS at $speedMps m/s", !sawOutliers)
        assertNotNull(movingAt)
        assertTrue("entered MOVING at $movingAt", movingAt!! <= 80_000L)
        assertReading(estimator.reading(), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 85_000L)
    }

    @Test fun fifteenMetresPerSecondThenStopNeverReportsOutliersAndReachesStationaryWithinThirtySeconds() {
        assertDriveThenStop(15.0)
    }

    @Test fun thirtyMetresPerSecondThenStopNeverReportsOutliersAndReachesStationaryWithinThirtySeconds() {
        assertDriveThenStop(30.0)
    }

    private fun assertDriveThenStop(speedMps: Double) {
        val estimator = estimator()
        var sawOutliers = false
        var movingAt: Long? = null
        var stationaryAt: Long? = null
        for (i in 0..12) {
            val t = i * 5000L
            val reading = estimator.observe(obs(t, speedMps * t / 1000.0, 0.0, 5f, speedMps.toFloat()))
            if (reading.reason == MovementReason.OUTLIERS) sawOutliers = true
            if (reading.state == MovementState.MOVING && movingAt == null) movingAt = t
        }
        for (t in 65_000L..120_000L step 5000L) {
            val reading = estimator.observe(obs(t, speedMps * 60.0, 0.0, 5f, 0f))
            if (reading.reason == MovementReason.OUTLIERS) sawOutliers = true
            if (reading.state == MovementState.STATIONARY && stationaryAt == null) stationaryAt = t
        }
        assertTrue("saw OUTLIERS at $speedMps m/s", !sawOutliers)
        assertNotNull("never MOVING at $speedMps m/s", movingAt)
        assertNotNull("never STATIONARY at $speedMps m/s", stationaryAt)
        assertTrue("STATIONARY at $stationaryAt", stationaryAt!! - 60_000L <= 30_000L)
        assertEquals(MovementReason.SPEED_BELOW_EXIT, estimator.reading().reason)
    }

    @Test fun singleThousandMetreJumpIsRejectedWhileWalkingAndWhileDriving() {
        val walking = estimator()
        walkToMoving(walking)
        assertReading(walking.observe(obs(25_000L, 1035.0, 0.0, speedMps = 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
        val driving = estimator()
        walkToMoving(driving, 15.0, 15f)
        assertReading(driving.observe(obs(25_000L, 1375.0, 0.0, speedMps = 15f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
        assertReading(driving.observe(obs(30_000L, 450.0, 0.0, speedMps = 15f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 30_000L)
    }

    @Test fun walkThenStopWithNoiseReachesStationaryWithinThirtySecondsOfStopping() {
        val estimator = estimator()
        val random = Random(42)
        var movingAt: Long? = null
        var stationaryAt: Long? = null
        var distance = 0.0
        for (t in 0L..60_000L step 5000L) {
            val walking = t <= 30_000L
            if (walking) distance += 1.4 * 5
            val reading = estimator.observe(obs(t, distance + random.nextGaussian() * 2.0, random.nextGaussian() * 2.0, 10f, if (walking) 1.4f else 0f))
            if (reading.state == MovementState.MOVING && movingAt == null) movingAt = t
            if (reading.state == MovementState.STATIONARY && stationaryAt == null) stationaryAt = t
        }
        assertNotNull("never entered MOVING", movingAt)
        assertNotNull(stationaryAt)
        assertTrue("STATIONARY at $stationaryAt", stationaryAt!! - 30_000L <= 30_000L)
        assertReading(estimator.reading(), MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 60_000L)
    }

    @Test fun seededJitterWithOsSpeedNeverEntersMovingAndSettlesStationary() {
        val estimator = estimator()
        val random = Random(42)
        var everMoving = false
        var last = estimator.reading()
        for (i in 0..12) {
            last = estimator.observe(obs(i * 5000L, random.nextGaussian() * 4.0, random.nextGaussian() * 4.0, 10f, (i % 5) * 0.1f))
            if (last.state == MovementState.MOVING) everMoving = true
        }
        assertTrue("jitter entered MOVING", !everMoving)
        assertReading(last, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 60_000L)
        val vetoed = estimator()
        for (i in 0..4) assertTrue(vetoed.observe(walkEast(i * 5000L, 1.4, 0.5f)).state != MovementState.MOVING)
    }

    @Test fun seededJitterAndCleanWalkWithMissingSpeedNeverEnterMoving() {
        val jitter = estimator()
        val random = Random(42)
        for (i in 0..12) {
            val reading = jitter.observe(obs(i * 5000L, random.nextGaussian() * 4.0, random.nextGaussian() * 4.0, 10f, null))
            assertTrue("jitter entered MOVING", reading.state != MovementState.MOVING)
        }
        val walk = estimator()
        for (i in 0..5) {
            val reading = walk.observe(walkEast(i * 5000L, 1.4, null))
            assertTrue("walk entered MOVING", reading.state != MovementState.MOVING)
        }
    }

    @Test fun missingSpeedWithCleanStationaryPositionsReachesStationary() {
        val estimator = estimator()
        var last = estimator.reading()
        for (i in 0..8) last = estimator.observe(obs(i * 5000L, 0.0, 0.0, 10f, null))
        assertReading(last, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 40_000L)
        val allowed = estimator()
        var state = MovementState.UNKNOWN
        for (i in 0..4) state = allowed.observe(walkEast(i * 5000L, 1.4, 0.6f)).state
        assertEquals(MovementState.MOVING, state)
    }

    @Test fun outliersAreRejectedAndThreeConsecutiveReinitialise() {
        val estimator = estimator()
        walkToMoving(estimator)
        assertReading(estimator.observe(obs(25_000L, 1000.0, 0.0, speedMps = 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
        assertReading(estimator.observe(walkEast(30_000L, 1.4, 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 30_000L)
        val second = estimator()
        walkToMoving(second)
        assertReading(second.observe(obs(25_000L, 5000.0, 0.0)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
        assertReading(second.observe(obs(30_000L, 5000.0, 0.0)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
        assertReading(second.observe(obs(35_000L, 5000.0, 0.0)), MovementState.UNKNOWN, MovementReason.OUTLIERS, 35_000L)
        var state = MovementState.UNKNOWN
        for (t in 40_000L..60_000L step 5000L) {
            state = second.observe(obs(t, 5000.0 + 15.0 * (t - 35_000L) / 1000.0, 0.0, speedMps = 15f)).state
        }
        assertEquals(MovementState.MOVING, state)
        assertEquals(MovementReason.SPEED_ABOVE_ENTER, second.reading().reason)
    }

    @Test fun invalidObservationsAreIgnoredWithoutThrowing() {
        val fresh = estimator()
        val bad = listOf<(Long) -> MovementObservation>(
            { t -> obs(t, 1.0, 0.0, accuracyM = 100.01f) },
            { t -> obs(t, 1.0, 0.0, accuracyM = null) },
            { t -> obs(t, 1.0, 0.0, accuracyM = -1f) },
            { t -> obs(t, 1.0, 0.0, accuracyM = Float.NaN) },
            { t -> obs(t, 1.0, 0.0, accuracyM = Float.POSITIVE_INFINITY) },
            { t -> MovementObservation(t, 90.0001, 106.0, 5f, null) },
            { t -> MovementObservation(t, -90.0001, 106.0, 5f, null) },
            { t -> MovementObservation(t, 10.0, 180.0001, 5f, null) },
            { t -> MovementObservation(t, 10.0, -180.0001, 5f, null) },
            { t -> MovementObservation(t, Double.NaN, 106.0, 5f, null) },
            { t -> MovementObservation(t, 10.0, Double.POSITIVE_INFINITY, 5f, null) },
            { t -> MovementObservation(t, Double.NaN, Double.NaN, Float.NaN, Float.NaN) },
            { t -> MovementObservation(t, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null, -1f) },
            { t -> MovementObservation(t, 10.0, 106.0, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY) },
        )
        var t = 0L
        for (make in bad) {
            assertReading(fresh.observe(make(t)), MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, null)
            t += 1000L
        }
        val estimator = estimator()
        walkToMoving(estimator)
        t = 21_000L
        for (make in bad) {
            assertReading(estimator.observe(make(t)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 20_000L)
            t += 1000L
        }
        assertEquals(t, estimator.observe(obs(t, 1.4 * t / 1000.0, 0.0, accuracyM = 100f, speedMps = 1.4f)).lastObservationMs)
        assertReading(estimator.observe(obs(t, 9000.0, 0.0, speedMps = 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, t)
        assertReading(estimator.observe(obs(t - 5000L, 9000.0, 0.0, speedMps = 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, t)
        assertReading(estimator.observe(walkEast(t + 5000L, 1.4, 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, t + 5000L)
    }

    @Test fun gapResetsFilterViaReadingAndViaObserve() {
        val estimator = estimator()
        walkToMoving(estimator)
        nowMs = 50_000L
        assertEquals(MovementState.MOVING, estimator.reading().state)
        nowMs = 50_001L
        assertReading(estimator.reading(), MovementState.UNKNOWN, MovementReason.GAP, null)
        assertReading(estimator.observe(walkEast(60_000L, 1.4, 1.4f)), MovementState.UNKNOWN, MovementReason.GAP, 60_000L)
        val second = estimator()
        walkToMoving(second)
        assertReading(second.observe(walkEast(50_001L, 1.4, 1.4f)), MovementState.UNKNOWN, MovementReason.GAP, 50_001L)
        var state = MovementState.UNKNOWN
        for (i in 1..4) state = second.observe(walkEast(50_001L + i * 5000L, 1.4, 1.4f)).state
        assertEquals(MovementState.MOVING, state)
        val third = estimator()
        walkToMoving(third)
        assertReading(third.observe(walkEast(50_000L, 1.4, 1.4f)), MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 50_000L)
    }

    @Test fun resetLeavesNoPreviousState() {
        val estimator = estimator()
        walkToMoving(estimator)
        estimator.reset()
        assertReading(estimator.reading(), MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, null)
        assertReading(estimator.observe(walkEast(0L, 1.4, 1.4f)), MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, 0L)
        var state = MovementState.UNKNOWN
        for (i in 1..5) state = estimator.observe(walkEast(i * 5000L, 1.4, 1.4f)).state
        assertEquals(MovementState.MOVING, state)
    }

    @Test fun longitudeWrapsAcrossTheAntimeridian() {
        val estimator = estimator()
        var state = MovementState.UNKNOWN
        for (i in 0..4) {
            var lon = 179.9999 + Math.toDegrees(1.4 * 5 * i / earthRadiusM)
            if (lon > 180.0) lon -= 360.0
            state = estimator.observe(MovementObservation(i * 5000L, 0.0, lon, 5f, 1.4f)).state
        }
        assertEquals(MovementState.MOVING, state)
    }

    @Test fun covarianceCorrectionUsesPriorP01SoAHundredMetreJumpAfterStationaryIsRejected() {
        val estimator = estimator()
        var last = estimator.reading()
        for (i in 0..12) last = estimator.observe(obs(i * 5000L, 0.0, 0.0, 5f, 0f))
        assertReading(last, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 60_000L)
        val jump = estimator.observe(obs(65_000L, 100.0, 0.0, 5f, 0f))
        assertReading(jump, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 60_000L)
    }

    private fun movingIn(eastMps: Double, northMps: Double, speedMps: Double): MovementReading {
        val estimator = estimator()
        var reading = estimator.reading()
        for (i in 0..4) {
            val t = i * 5000L
            reading = estimator.observe(obs(t, eastMps * t / 1000.0, northMps * t / 1000.0, 5f, speedMps.toFloat()))
        }
        return reading
    }

    private fun assertCourse(reading: MovementReading, expectedDeg: Double) {
        assertEquals(MovementState.MOVING, reading.state)
        val course = reading.courseDeg
        assertNotNull(course)
        assertTrue("course $course outside [0, 360)", course!! >= 0.0 && course < 360.0)
        val diff = Math.abs(course - expectedDeg) % 360.0
        assertTrue("course $course expected $expectedDeg", minOf(diff, 360.0 - diff) < 5.0)
    }

    @Test fun courseIsClockwiseFromNorthForCardinalDirections() {
        assertCourse(movingIn(0.0, 3.0, 3.0), 0.0)
        assertCourse(movingIn(3.0, 0.0, 3.0), 90.0)
        assertCourse(movingIn(0.0, -3.0, 3.0), 180.0)
        assertCourse(movingIn(-3.0, 0.0, 3.0), 270.0)
    }

    @Test fun courseNeedsMovingStateAndAtLeastTwoMetresPerSecond() {
        assertEquals(null, movingIn(0.0, 1.9, 1.9).courseDeg)
        assertNotNull(movingIn(0.0, 2.1, 2.1).courseDeg)
        val stationary = estimator()
        var reading = stationary.reading()
        assertEquals(null, reading.courseDeg)
        for (i in 0..5) reading = stationary.observe(obs(i * 5000L, 0.0, 0.0, 5f, 0f))
        assertEquals(MovementState.STATIONARY, reading.state)
        assertEquals(null, reading.courseDeg)
    }

    private fun settledStationary(estimator: MovementEstimator) {
        var reading = estimator.reading()
        for (i in 0..5) reading = estimator.observe(obs(i * 5000L, 0.0, 0.0, 5f, 0f))
        assertEquals(MovementState.STATIONARY, reading.state)
    }

    @Test fun gapLimitFollowsTheGivenValueOnBothPaths() {
        var limitMs = 110_000L
        val estimator = MovementEstimator(gapLimitMs = { limitMs }) { nowMs }
        settledStationary(estimator)
        nowMs = 135_000L
        assertEquals(MovementState.STATIONARY, estimator.reading().state)
        assertEquals(MovementState.STATIONARY, estimator.observe(obs(135_000L, 0.0, 0.0, 5f, 0f)).state)
        nowMs = 245_001L
        assertEquals(MovementReason.GAP, estimator.reading().reason)

        val observing = MovementEstimator(gapLimitMs = { limitMs }) { nowMs }
        settledStationary(observing)
        assertEquals(MovementReason.GAP, observing.observe(obs(135_001L, 0.0, 0.0, 5f, 0f)).reason)

        limitMs = 35_000L
        nowMs = 0L
        val shorter = MovementEstimator(gapLimitMs = { limitMs }) { nowMs }
        settledStationary(shorter)
        nowMs = 60_000L
        assertEquals(MovementState.STATIONARY, shorter.reading().state)
        nowMs = 60_001L
        assertEquals(MovementState.UNKNOWN, shorter.reading().state)
    }

    @Test fun afterAPauseTheStateIsKeptAndAWalkIsRecognisedWithinTwentySeconds() {
        for (accuracyM in listOf(5f, 10f)) {
            val estimator = MovementEstimator(gapLimitMs = { 110_000L }) { nowMs }
            settledStationary(estimator)
            val first = estimator.observe(obs(115_000L, 14.0, 0.0, accuracyM, 1.4f))
            assertReading(first, MovementState.STATIONARY, MovementReason.SPEED_BELOW_EXIT, 115_000L)
            var movingAt: Long? = null
            for (t in 120_000L..135_000L step 5000L) {
                val reading = estimator.observe(obs(t, 14.0 + 1.4 * (t - 115_000L) / 1000.0, 0.0, accuracyM, 1.4f))
                if (reading.state == MovementState.MOVING && movingAt == null) movingAt = t
            }
            assertNotNull("accuracy $accuracyM never entered MOVING", movingAt)
        }
    }

}
