package com.familyconnect.app.core.location

import com.familyconnect.app.core.location.MovementState.MOVING
import com.familyconnect.app.core.location.MovementState.STATIONARY
import com.familyconnect.app.core.location.MovementState.UNKNOWN
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcquisitionPolicyTest {
    private val policy = AcquisitionPolicy()
    private fun seconds(d: AcquisitionDecision) = d.interval.seconds

    @Test fun cadenceFollowsTheMovementState() {
        assertEquals(15, seconds(policy.next(MOVING, 20.0, 8.0)))
        assertEquals(30, seconds(policy.next(UNKNOWN, 5.0, 8.0)))
        assertEquals(AcquisitionDecision(Duration.ofSeconds(90), "stationary"), policy.next(STATIONARY, 5.0, 8.0))
    }

    @Test fun aStationaryFixThatMovedProbesAtTheMovingCadence() {
        assertEquals(90, seconds(policy.next(STATIONARY, 38.0, 8.0))) // within 30 m + accuracy
        assertEquals(AcquisitionDecision(Duration.ofSeconds(15), "possible movement: probing"), policy.next(STATIONARY, 39.0, 8.0))
    }

    @Test fun aMissingFixTriesAgainSoonerThanTheStationaryCadence() {
        assertEquals(AcquisitionDecision(Duration.ofSeconds(30), "no fix: trying again sooner"), policy.next(STATIONARY, null, null))
    }

    @Test fun neverWaitsLongerThan90Seconds() {
        val slow = AcquisitionPolicy(AcquisitionConfig(stationary = Duration.ofMinutes(10), unknown = Duration.ofMinutes(5)))
        listOf(slow.next(STATIONARY, 0.0, 8.0), slow.next(UNKNOWN, 0.0, 8.0), slow.next(STATIONARY, null, null)).forEach {
            assertTrue(it.interval <= AcquisitionPolicy.MAX_INTERVAL)
        }
    }

    @Test fun theControllerNeverObservesPastTheHeartbeatDeadline() {
        val controller = AdaptiveSendController()
        controller.onFix(0, 0.5, 0.5, 8.0)
        controller.onResult(0, 0.5, 0.5, 8.0, acknowledged = true)
        // Held at 30 s; even if the next cadence were 90 s, the next request comes by 90 s after the shared fix.
        controller.onFix(30_000, 0.5, 0.5, 8.0)
        assertTrue(controller.nextObservationDelay() <= Duration.ofSeconds(60))
        val d = controller.diagnostics
        assertEquals(listOf(2, 2, 1, 1), listOf(d.requests, d.fixes, d.attempts, d.acknowledged))
    }
}
