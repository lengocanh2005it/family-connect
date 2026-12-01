package com.familyconnect.app.core.location

import com.familyconnect.app.core.location.MovementState.MOVING
import com.familyconnect.app.core.location.MovementState.STATIONARY
import com.familyconnect.app.core.location.MovementState.UNKNOWN
import com.familyconnect.app.core.location.replay.SyntheticTraces
import com.familyconnect.app.core.location.replay.Trace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementEstimatorTest {
    /** Runs the estimator over a replay trace, observing every [everyS] seconds; returns (second, new state). */
    private fun transitions(trace: Trace, everyS: Int = 1): List<Pair<Long, MovementState>> {
        val estimator = MovementEstimator()
        return trace.points.filter { (it.tMs / 1000) % everyS == 0L }.mapNotNull { p ->
            val o = p.obs ?: return@mapNotNull null
            val e = estimator.update(MovementFix(p.tMs, o.lat, o.lon, o.accuracyM))
            if (e.changed) p.tMs / 1000 to e.state else null
        }
    }

    private fun trace(spec: SyntheticTraces.Spec) = SyntheticTraces.generate(spec)

    private fun still(estimator: MovementEstimator, fromS: Int, toS: Int, lat: Double = 0.5) =
        (fromS..toS).map { estimator.update(MovementFix(it * 1000L, lat, 0.5, 8.0)) }.last()

    @Test fun stationaryJitterAndAnOutlierNeverLookLikeMovement() {
        listOf(1, 15, 30).forEach { every ->
            assertEquals("every $every s", listOf(STATIONARY), transitions(trace(SyntheticTraces.stationary), every).map { it.second })
        }
    }

    @Test fun stopAndGoTransitionsWithinTheDocumentedDelays() {
        // Truth: still 0..180 s, walk to 420 s, still to 600 s, walk to 900 s.
        listOf(1, 15, 30).forEach { every ->
            val t = transitions(trace(SyntheticTraces.stopAndGo), every)
            assertEquals("every $every s", listOf(STATIONARY, MOVING, STATIONARY, MOVING), t.map { it.second })
            val moving = 15 + 3 * every
            val stopping = 35 + 3 * every
            assertTrue("start $t", t[1].first in 180..180L + moving)
            assertTrue("stop $t", t[2].first in 420..420L + stopping)
            assertTrue("restart $t", t[3].first in 600..600L + moving)
        }
    }

    @Test fun walkingIsMovingWithAHeading() {
        val estimator = MovementEstimator()
        val last = trace(SyntheticTraces.walkingTurn).points.take(120)
            .map { p -> p.obs!!.let { estimator.update(MovementFix(p.tMs, it.lat, it.lon, it.accuracyM)) } }.last()
        assertEquals(MOVING, last.state)
        assertEquals(90.0, last.headingDeg!!, 25.0) // east
    }

    @Test fun rejectsAnOutlierAndRecoversWhenTheJumpIsReal() {
        val estimator = MovementEstimator()
        assertEquals(STATIONARY, still(estimator, 0, 60).state)
        val jump = 0.5 + 300 / LocalFrame.METRES_PER_DEG
        assertEquals("rejected an outlier", estimator.update(MovementFix(61_000, jump, 0.5, 8.0)).reason)
        assertEquals(STATIONARY, estimator.update(MovementFix(62_000, 0.5, 0.5, 8.0)).state)
        estimator.update(MovementFix(63_000, jump, 0.5, 8.0))
        estimator.update(MovementFix(64_000, jump, 0.5, 8.0))
        val recovered = estimator.update(MovementFix(65_000, jump, 0.5, 8.0))
        assertEquals(UNKNOWN, recovered.state)
        assertTrue(recovered.changed)
        assertEquals(STATIONARY, still(estimator, 66, 130, lat = jump).state)
    }

    @Test fun aLongGapResetsToUnknown() {
        val estimator = MovementEstimator()
        still(estimator, 0, 60)
        val after = estimator.update(MovementFix(260_000, 0.5, 0.5, 8.0))
        assertEquals(UNKNOWN, after.state)
        assertEquals("no fix for 200 s", after.reason)
        assertEquals(null, after.speedMps)
    }

    @Test fun ignoresInvalidDuplicateAndOutOfOrderFixes() {
        val estimator = MovementEstimator()
        still(estimator, 0, 60)
        assertEquals("ignored a fix that is not newer", estimator.update(MovementFix(60_000, 0.6, 0.5, 8.0)).reason)
        assertEquals("ignored a fix that is not newer", estimator.update(MovementFix(10_000, 0.6, 0.5, 8.0)).reason)
        assertEquals("ignored an invalid fix", estimator.update(MovementFix(61_000, Double.NaN, 0.5, 8.0)).reason)
        assertEquals("ignored an invalid fix", estimator.update(MovementFix(61_000, 0.5, 0.5, 0.0)).reason)
        assertEquals(STATIONARY, estimator.update(MovementFix(61_000, 0.5, 0.5, 8.0)).state)
    }

    @Test fun poorAccuracyAloneNeverCreatesMovement() {
        val estimator = MovementEstimator()
        val states = (0..120).map { s ->
            estimator.update(MovementFix(s * 1000L, 0.5 + 2.0 * s / LocalFrame.METRES_PER_DEG, 0.5, 80.0)).state
        }
        assertFalse(MOVING in states)
    }

    @Test fun resetForgetsThePreviousSession() {
        val estimator = MovementEstimator()
        still(estimator, 0, 60)
        estimator.reset()
        assertEquals(UNKNOWN, estimator.update(MovementFix(61_000, 0.5, 0.5, 8.0)).state)
    }
}
