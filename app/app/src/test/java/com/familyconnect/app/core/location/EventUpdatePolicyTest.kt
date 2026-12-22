package com.familyconnect.app.core.location

import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Test

class EventUpdatePolicyTest {
    private val earthRadiusM = 6371000.0
    private val originLat = 10.0
    private val originLon = 106.0
    private val policy = EventUpdatePolicy()

    private fun at(t: Long, eastM: Double = 0.0, northM: Double = 0.0, accuracyM: Float? = 5f) = MovementObservation(
        t,
        originLat + Math.toDegrees(northM / earthRadiusM),
        originLon + Math.toDegrees(eastM / (earthRadiusM * cos(Math.toRadians(originLat)))),
        accuracyM,
        null,
    )

    private fun reading(
        observation: MovementObservation,
        state: MovementState = MovementState.STATIONARY,
        courseDeg: Double? = null,
        accepted: Boolean = true,
    ) = MovementReading(state, MovementReason.NOT_ENOUGH_EVIDENCE, if (accepted) observation.elapsedMs else null, courseDeg)

    private fun EventUpdatePolicy.acknowledge(
        o: MovementObservation,
        state: MovementState = MovementState.STATIONARY,
        courseDeg: Double? = null,
    ) {
        val r = reading(o, state, courseDeg)
        attemptStarted(o, r, retry = false)
        acknowledged(o.latitude, o.longitude, o.accuracyM!!.toDouble())
    }

    private fun EventUpdatePolicy.decide(
        o: MovementObservation,
        sinceStartMs: Long = o.elapsedMs,
        sinceAckMs: Long? = o.elapsedMs,
        pendingAgeMs: Long? = null,
        batteryPct: Int? = 80,
        state: MovementState = MovementState.STATIONARY,
        courseDeg: Double? = null,
        accepted: Boolean = true,
    ) = decide(o, reading(o, state, courseDeg, accepted), sinceStartMs, sinceAckMs, pendingAgeMs, batteryPct)

    private fun assertDecision(decision: EventDecision, action: EventAction, reason: EventReason) {
        assertEquals(action, decision.action)
        assertEquals(reason, decision.reason)
    }

    @Test fun invalidFixIsHeldBeforeEveryOtherRuleAndNeverThrows() {
        val bad = listOf(
            at(0, accuracyM = null), at(0, accuracyM = Float.NaN), at(0, accuracyM = -1f),
            at(0, accuracyM = Float.POSITIVE_INFINITY),
            MovementObservation(0, 90.0001, 106.0, 5f, null), MovementObservation(0, 10.0, -180.0001, 5f, null),
            MovementObservation(0, Double.NaN, 106.0, 5f, null), MovementObservation(0, 10.0, Double.POSITIVE_INFINITY, 5f, null),
        )
        for (o in bad) {
            assertDecision(policy.decide(o, reading(o), sinceStartMs = 100_000, sinceAckMs = null, pendingAgeMs = 1_000, batteryPct = 5), EventAction.HOLD, EventReason.INVALID_FIX)
        }
    }

    @Test fun spacingHoldsUntilTenSecondsAndAllowsOneSecondEarly() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(8_999, northM = 100.0), state = MovementState.MOVING), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(9_000, northM = 100.0), state = MovementState.MOVING), EventAction.SEND, EventReason.STARTED_MOVING)
    }

    @Test fun failedAttemptWaitsFifteenSecondsAndRetryClearsTheFailure() {
        policy.acknowledge(at(0))
        policy.attemptStarted(at(5_000), reading(at(5_000)), retry = false)
        policy.failed()
        assertDecision(policy.decide(at(18_999, northM = 100.0), state = MovementState.MOVING), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(19_000, northM = 100.0), state = MovementState.MOVING), EventAction.SEND, EventReason.STARTED_MOVING)
    }

    @Test fun pendingFailedSampleIsRetriedBeforeThirtySeconds() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(20_000), pendingAgeMs = 29_999), EventAction.RETRY, EventReason.RETRY)
        assertDecision(policy.decide(at(20_000), pendingAgeMs = 30_000), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun firstFixRequiresAccuracyOfAtMostOneHundredMetres() {
        assertDecision(policy.decide(at(10_000, accuracyM = 100f), sinceStartMs = 10_000, sinceAckMs = null), EventAction.SEND, EventReason.FIRST_FIX)
        assertDecision(policy.decide(at(10_000, accuracyM = 100.1f), sinceStartMs = 10_000, sinceAckMs = null), EventAction.HOLD, EventReason.POOR_ACCURACY)
    }

    @Test fun firstFixIsEligibleImmediatelyWhenNothingWasEverSent() {
        assertDecision(policy.decide(at(0), sinceStartMs = 0, sinceAckMs = null), EventAction.SEND, EventReason.FIRST_FIX)
    }

    @Test fun restartUsesSinceAckForSpacingBeforeFirstFix() {
        assertDecision(policy.decide(at(0), sinceStartMs = 100_000, sinceAckMs = 3_000), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(0), sinceStartMs = 100_000, sinceAckMs = 9_000), EventAction.SEND, EventReason.FIRST_FIX)
    }

    @Test fun sinceAckWinsOverSinceStartForMaxWait() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(20_000), sinceStartMs = 500_000, sinceAckMs = 20_000), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(policy.decide(at(20_000), sinceStartMs = 500_000, sinceAckMs = 89_000), EventAction.SEND, EventReason.MAX_WAIT)
    }

    @Test fun maxWaitSendsAtEightyNineSecondsBeforeLowBatteryAndPoorAccuracy() {
        policy.acknowledge(at(0))
        val poor = at(50_000, accuracyM = 80f)
        assertDecision(policy.decide(poor, sinceAckMs = 88_999, batteryPct = 5), EventAction.HOLD, EventReason.LOW_BATTERY)
        assertDecision(policy.decide(poor, sinceAckMs = 89_000, batteryPct = 5), EventAction.SEND, EventReason.MAX_WAIT)
    }

    @Test fun batteryIsLowOnlyFromZeroUpToFifteenPercent() {
        policy.acknowledge(at(0))
        val o = at(20_000)
        for (pct in listOf(0, 14)) assertDecision(policy.decide(o, batteryPct = pct), EventAction.HOLD, EventReason.LOW_BATTERY)
        for (pct in listOf(15, 100, -1, 101, null)) assertDecision(policy.decide(o, batteryPct = pct), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun accuracyAboveFiftyMetresIsPoor() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(20_000, accuracyM = 50f)), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(policy.decide(at(20_000, accuracyM = 50.1f)), EventAction.HOLD, EventReason.POOR_ACCURACY)
    }

    @Test fun observationNotAcceptedByEstimatorIsAnOutlier() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(20_000), state = MovementState.MOVING, accepted = false), EventAction.HOLD, EventReason.OUTLIER)
    }

    @Test fun stateChangesBetweenStationaryAndMovingSend() {
        policy.acknowledge(at(0), state = MovementState.STATIONARY)
        assertDecision(policy.decide(at(20_000), state = MovementState.MOVING), EventAction.SEND, EventReason.STARTED_MOVING)
        val moving = EventUpdatePolicy()
        moving.acknowledge(at(0), state = MovementState.MOVING)
        assertDecision(moving.decide(at(20_000), state = MovementState.STATIONARY), EventAction.SEND, EventReason.STOPPED_MOVING)
    }

    @Test fun oneDeviatingCourseDoesNotSendAndTwoInARowDo() {
        policy.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        assertDecision(policy.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(policy.decide(at(35_000), state = MovementState.MOVING, courseDeg = 90.0), EventAction.SEND, EventReason.TURNED)
    }

    @Test fun turnNeedsMoreThanFortyFiveDegreesAcrossNorth() {
        val at45 = EventUpdatePolicy()
        at45.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        at45.decide(at(20_000), state = MovementState.MOVING, courseDeg = 45.0)
        assertDecision(at45.decide(at(35_000), state = MovementState.MOVING, courseDeg = 45.0), EventAction.HOLD, EventReason.NO_CHANGE)
        val across = EventUpdatePolicy()
        across.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 350.0)
        across.decide(at(20_000), state = MovementState.MOVING, courseDeg = 40.0)
        assertDecision(across.decide(at(35_000), state = MovementState.MOVING, courseDeg = 40.0), EventAction.SEND, EventReason.TURNED)
        val slight = EventUpdatePolicy()
        slight.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 350.0)
        slight.decide(at(20_000), state = MovementState.MOVING, courseDeg = 35.0)
        assertDecision(slight.decide(at(35_000), state = MovementState.MOVING, courseDeg = 35.0), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun missingCourseClearsPreviousCourseAndNeverSendsTurned() {
        val p = EventUpdatePolicy()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        p.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0)
        assertDecision(p.decide(at(35_000), state = MovementState.MOVING, courseDeg = null), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(50_000), state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun movedNeedsMoreThanFiftyMetresAndMoreThanBothAccuracies() {
        policy.acknowledge(at(0, accuracyM = 5f))
        assertDecision(policy.decide(at(20_000, northM = 50.0)), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(policy.decide(at(20_000, northM = 50.001)), EventAction.SEND, EventReason.MOVED)
        val sum = EventUpdatePolicy()
        sum.acknowledge(at(0, accuracyM = 30f))
        assertDecision(sum.decide(at(20_000, northM = 60.0, accuracyM = 29.9f)), EventAction.SEND, EventReason.MOVED)
        assertDecision(sum.decide(at(20_000, northM = 60.0, accuracyM = 30.1f)), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun movedInsideFifteenSecondsHoldsMinSpacing() {
        policy.acknowledge(at(0))
        assertDecision(policy.decide(at(10_000, northM = 100.0)), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(13_999, northM = 100.0)), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(14_000, northM = 100.0)), EventAction.SEND, EventReason.MOVED)
    }

    @Test fun minSpacingComesBeforeEveryRuleExceptInvalidFix() {
        policy.acknowledge(at(0))
        val early = at(1_000, northM = 100.0, accuracyM = 80f)
        assertDecision(policy.decide(early, sinceAckMs = 100_000, pendingAgeMs = 1_000, batteryPct = 5, state = MovementState.MOVING), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(early.copy(accuracyM = null), sinceAckMs = 100_000), EventAction.HOLD, EventReason.INVALID_FIX)
    }

    @Test fun retryComesBeforeFirstFixAndMaxWait() {
        policy.attemptStarted(at(0), reading(at(0)), retry = false)
        policy.failed()
        assertDecision(policy.decide(at(15_000, accuracyM = 10f), sinceStartMs = 100_000, sinceAckMs = null, pendingAgeMs = 10_000), EventAction.RETRY, EventReason.RETRY)
    }

    @Test fun unknownStateAdoptsFirstKnownStateWithoutSending() {
        val p = EventUpdatePolicy()
        p.acknowledged(at(0).latitude, at(0).longitude, 5.0)
        assertDecision(p.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.MOVING), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(35_000), sinceAckMs = 35_000, state = MovementState.STATIONARY), EventAction.SEND, EventReason.STOPPED_MOVING)
        val s = EventUpdatePolicy()
        s.acknowledged(at(0).latitude, at(0).longitude, 5.0)
        assertDecision(s.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.STATIONARY), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(s.decide(at(35_000), sinceAckMs = 35_000, state = MovementState.MOVING), EventAction.SEND, EventReason.STARTED_MOVING)
    }

    @Test fun unknownCourseAdoptsFirstKnownCourseWithoutSending() {
        val p = EventUpdatePolicy()
        p.acknowledged(at(0).latitude, at(0).longitude, 5.0)
        assertDecision(p.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(35_000), sinceAckMs = 35_000, state = MovementState.MOVING, courseDeg = 0.0), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(50_000), sinceAckMs = 50_000, state = MovementState.MOVING, courseDeg = 0.0), EventAction.SEND, EventReason.TURNED)
    }

    @Test fun maxWaitSendsWithoutAnAcknowledgedSampleEvenAboveOneHundredMetres() {
        assertDecision(policy.decide(at(0, accuracyM = 150f), sinceStartMs = 88_999, sinceAckMs = null), EventAction.HOLD, EventReason.POOR_ACCURACY)
        assertDecision(policy.decide(at(0, accuracyM = 150f), sinceStartMs = 89_000, sinceAckMs = null), EventAction.SEND, EventReason.MAX_WAIT)
    }

    @Test fun unacceptedObservationDoesNotSetPreviousCourseOrAdoptStateOrCourse() {
        val p = EventUpdatePolicy()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        assertDecision(p.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0, accepted = false), EventAction.HOLD, EventReason.OUTLIER)
        assertDecision(p.decide(at(35_000), state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
        val q = EventUpdatePolicy()
        q.acknowledged(at(0).latitude, at(0).longitude, 5.0)
        assertDecision(q.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.MOVING, courseDeg = 90.0, accepted = false), EventAction.HOLD, EventReason.OUTLIER)
        assertDecision(q.decide(at(35_000), sinceAckMs = 35_000, state = MovementState.STATIONARY), EventAction.HOLD, EventReason.NO_CHANGE)
        val r = EventUpdatePolicy()
        r.acknowledged(at(0).latitude, at(0).longitude, 5.0)
        assertDecision(r.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.MOVING, courseDeg = 0.0, accepted = false), EventAction.HOLD, EventReason.OUTLIER)
        assertDecision(r.decide(at(35_000), sinceAckMs = 35_000, state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(r.decide(at(50_000), sinceAckMs = 50_000, state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun retryKeepsTheRememberedSampleWhenTheRetryObservationDiffers() {
        val p = EventUpdatePolicy()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        val first = at(20_000, northM = 100.0)
        p.attemptStarted(first, reading(first, state = MovementState.MOVING, courseDeg = 0.0), retry = false)
        p.failed()
        val retryObs = at(35_000, northM = 200.0)
        p.attemptStarted(retryObs, reading(retryObs, state = MovementState.STATIONARY, courseDeg = null), retry = true)
        p.acknowledged(first.latitude, first.longitude, 5.0)
        assertDecision(p.decide(at(50_000, northM = 100.0), state = MovementState.STATIONARY), EventAction.SEND, EventReason.STOPPED_MOVING)
        assertDecision(p.decide(at(65_000, northM = 100.0), state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(80_000, northM = 100.0), state = MovementState.MOVING, courseDeg = 90.0), EventAction.SEND, EventReason.TURNED)
    }

    @Test fun failedSendLeavesComparisonPointUnchangedAndChangeIsSentLater() {
        policy.acknowledge(at(0))
        val moved = at(20_000, northM = 100.0)
        assertDecision(policy.decide(moved), EventAction.SEND, EventReason.MOVED)
        policy.attemptStarted(moved, reading(moved), retry = false)
        policy.failed()
        assertDecision(policy.decide(at(35_000, northM = 100.0), pendingAgeMs = 30_000), EventAction.SEND, EventReason.MOVED)
    }

    @Test fun acknowledgedRetryBecomesComparisonPointWithRememberedStateAndCourse() {
        val p = EventUpdatePolicy()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        val moved = at(20_000, northM = 100.0)
        val movedReading = reading(moved, state = MovementState.MOVING, courseDeg = 0.0)
        assertDecision(p.decide(moved, movedReading, sinceStartMs = 20_000, sinceAckMs = 20_000, pendingAgeMs = null, batteryPct = 80), EventAction.SEND, EventReason.MOVED)
        p.attemptStarted(moved, movedReading, retry = false)
        p.failed()
        val retryObs = at(35_000, northM = 100.0)
        val retryReading = reading(retryObs, state = MovementState.MOVING, courseDeg = 0.0)
        assertDecision(p.decide(retryObs, retryReading, sinceStartMs = 35_000, sinceAckMs = 35_000, pendingAgeMs = 15_000, batteryPct = 80), EventAction.RETRY, EventReason.RETRY)
        p.attemptStarted(retryObs, retryReading, retry = true)
        p.acknowledged(moved.latitude, moved.longitude, 5.0)
        assertDecision(p.decide(at(50_000, northM = 100.0), reading(at(50_000, northM = 100.0), MovementState.MOVING, 90.0), sinceStartMs = 50_000, sinceAckMs = 50_000, pendingAgeMs = null, batteryPct = 80), EventAction.HOLD, EventReason.NO_CHANGE)
        assertDecision(p.decide(at(65_000, northM = 100.0), reading(at(65_000, northM = 100.0), MovementState.MOVING, 90.0), sinceStartMs = 65_000, sinceAckMs = 65_000, pendingAgeMs = null, batteryPct = 80), EventAction.SEND, EventReason.TURNED)
        assertDecision(p.decide(at(80_000, northM = 100.0), reading(at(80_000, northM = 100.0), MovementState.STATIONARY, null), sinceStartMs = 80_000, sinceAckMs = 80_000, pendingAgeMs = null, batteryPct = 80), EventAction.SEND, EventReason.STOPPED_MOVING)
    }

    @Test fun acknowledgementWithoutAnAttemptForgetsLastAttemptAndState() {
        policy.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        policy.attemptStarted(at(5_000), reading(at(5_000), MovementState.MOVING, 0.0), retry = false)
        policy.failed()
        policy.acknowledged(at(1_000).latitude, at(1_000).longitude, 5.0)
        assertDecision(policy.decide(at(50_000, northM = 100.0), sinceAckMs = 8_999, state = MovementState.UNKNOWN), EventAction.HOLD, EventReason.MIN_SPACING)
        assertDecision(policy.decide(at(50_000), sinceAckMs = 20_000, state = MovementState.STATIONARY), EventAction.HOLD, EventReason.NO_CHANGE)
        val mismatch = EventUpdatePolicy()
        mismatch.attemptStarted(at(0), reading(at(0), MovementState.MOVING, 90.0), retry = false)
        val other = at(5_000, northM = 5.0)
        mismatch.acknowledged(other.latitude, other.longitude, 5.0)
        assertDecision(mismatch.decide(at(20_000), sinceAckMs = 20_000, state = MovementState.STATIONARY), EventAction.HOLD, EventReason.NO_CHANGE)
    }

    @Test fun resetLeavesNothingFromThePreviousShare() {
        policy.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        policy.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0)
        policy.attemptStarted(at(20_000), reading(at(20_000), MovementState.MOVING, 90.0), retry = false)
        policy.failed()
        policy.reset()
        assertDecision(policy.decide(at(0), sinceStartMs = 0, sinceAckMs = null), EventAction.SEND, EventReason.FIRST_FIX)
        val p = EventUpdatePolicy()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        p.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0)
        p.reset()
        p.acknowledge(at(0), state = MovementState.MOVING, courseDeg = 0.0)
        assertDecision(p.decide(at(20_000), state = MovementState.MOVING, courseDeg = 90.0), EventAction.HOLD, EventReason.NO_CHANGE)
    }
}
