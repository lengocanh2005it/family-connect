package com.familyconnect.app.core.location

import com.familyconnect.app.core.location.MovementState.MOVING
import com.familyconnect.app.core.location.MovementState.STATIONARY
import com.familyconnect.app.core.location.MovementState.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class EventSendPolicyTest {
    private val policy = EventSendPolicy()
    private val shared = SharedState(atMs = 0, lat = 0.5, lon = 0.5, accuracyM = 10.0, movement = STATIONARY, headingDeg = null)

    /** A fix [northM] metres north of the shared one, observed at [atS] seconds. */
    private fun decide(
        atS: Long = 30,
        northM: Double = 0.0,
        accuracyM: Double = 10.0,
        state: MovementState = STATIONARY,
        heading: Double? = null,
        shared: SharedState? = this.shared,
        lastAttemptS: Long? = 0,
        failed: Boolean = false,
    ) = policy.decide(
        atS * 1000, 0.5 + northM / LocalFrame.METRES_PER_DEG, 0.5, accuracyM,
        MovementEstimate(state, null, heading, "test"), shared, lastAttemptS?.times(1000), failed,
    )

    @Test fun theFirstFixIsSentAtOnceEvenIfPoor() {
        assertEquals(SendDecision(true, "first fix"), decide(shared = null, lastAttemptS = null, accuracyM = 300.0))
        assertEquals(false, decide(atS = 10, shared = null, lastAttemptS = 0, failed = true).send)
        assertEquals(true, decide(atS = 15, shared = null, lastAttemptS = 0, failed = true).send)
    }

    @Test fun deviationBoundary() {
        assertEquals(false, decide(northM = 49.0).send)
        assertEquals(SendDecision(true, "moved 51 m"), decide(northM = 51.5))
        // With poor-ish accuracy the fix must also move more than both accuracies together.
        assertEquals(false, decide(northM = 53.0, accuracyM = 45.0).send)
    }

    @Test fun heartbeatAt90SecondsEvenWithPoorAccuracy() {
        assertEquals(false, decide(atS = 89).send)
        assertEquals(SendDecision(true, "heartbeat: 90 s since the last shared fix"), decide(atS = 90, accuracyM = 200.0))
    }

    @Test fun poorAccuracyNeverTriggersAnEarlySend() {
        assertEquals(SendDecision(false, "poor accuracy (80 m)"), decide(northM = 500.0, accuracyM = 80.0))
    }

    @Test fun minimumSpacingAndRetrySpacingPreventASendStorm() {
        assertEquals(SendDecision(false, "last send too recent"), decide(atS = 4, northM = 500.0, lastAttemptS = 0))
        assertEquals(true, decide(atS = 5, northM = 500.0, lastAttemptS = 0).send)
        assertEquals(SendDecision(false, "retrying after a failed send"), decide(atS = 14, northM = 500.0, failed = true))
        assertEquals(true, decide(atS = 15, northM = 500.0, failed = true).send)
    }

    @Test fun movementChangesAreSent() {
        assertEquals(SendDecision(true, "started moving"), decide(state = MOVING))
        assertEquals(SendDecision(true, "stopped"), decide(state = STATIONARY, shared = shared.copy(movement = MOVING)))
        assertEquals(false, decide(state = UNKNOWN, shared = shared.copy(movement = MOVING)).send)
        assertEquals(false, decide(state = STATIONARY, shared = shared.copy(movement = UNKNOWN)).send)
    }

    @Test fun aTurnWhileMovingIsSent() {
        val moving = shared.copy(movement = MOVING, headingDeg = 90.0)
        assertEquals(SendDecision(true, "turned 90°"), decide(state = MOVING, heading = 0.0, northM = 20.0, shared = moving))
        assertEquals(false, decide(state = MOVING, heading = 50.0, northM = 20.0, shared = moving).send) // 40°
        assertEquals(false, decide(state = MOVING, heading = 0.0, northM = 10.0, shared = moving).send) // too short
        assertEquals(true, decide(state = MOVING, heading = 300.0, northM = 20.0, shared = moving.copy(headingDeg = 20.0)).send) // 80° across north
    }

    @Test fun aFailedSendKeepsTheOldSharedStateInTheController() {
        val controller = AdaptiveSendController()
        assertEquals(true, controller.onFix(0, 0.5, 0.5, 10.0).send)
        controller.onResult(0, 0.5, 0.5, 10.0, acknowledged = false)
        assertEquals(SendDecision(false, "first fix: retrying soon"), controller.onFix(10_000, 0.5, 0.5, 10.0))
        assertEquals(SendDecision(true, "first fix"), controller.onFix(15_000, 0.5, 0.5, 10.0))
        controller.onResult(15_000, 0.5, 0.5, 10.0, acknowledged = true)
        assertEquals(false, controller.onFix(30_000, 0.5, 0.5, 10.0).send)
        assertEquals(SendDecision(false, "no fix"), controller.onFix(45_000, null, null, null))
    }
}
