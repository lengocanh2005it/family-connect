package com.familyconnect.app.core.location

import com.familyconnect.app.core.location.AcquisitionMode.CHECKING
import com.familyconnect.app.core.location.AcquisitionMode.DEFAULT
import com.familyconnect.app.core.location.AcquisitionMode.PAUSED
import com.familyconnect.app.core.location.AcquisitionMode.PROBING
import com.familyconnect.app.core.location.AcquisitionMode.SETTLING
import com.familyconnect.app.core.location.MovementState.MOVING
import com.familyconnect.app.core.location.MovementState.STATIONARY
import com.familyconnect.app.core.location.MovementState.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AcquisitionPlannerTest {
    private val planner = AcquisitionPlanner()
    private var state = UNKNOWN
    private var confirmedAt: Long? = 0L
    private var pending = false
    private var battery: Int? = 80

    private fun tick(tSec: Double) = planner.update((tSec * 1000).toLong(), state, confirmedAt, pending, battery)
    private fun tick(tSec: Int) = tick(tSec.toDouble())

    /** One accepted observation, then an update. */
    private fun see(tSec: Int, speed: Float? = 0f, eastM: Double = 0.0, accuracyM: Float? = 5f, accepted: Boolean = true): AcquisitionPlan {
        val ms = tSec * 1000L
        val observation = MovementObservation(ms, 0.0, eastM / 111_194.93, accuracyM, speed)
        planner.observed(observation, MovementReading(state, MovementReason.NOT_ENOUGH_EVIDENCE, if (accepted) ms else null))
        return tick(tSec)
    }

    private fun assertPlan(plan: AcquisitionPlan?, mode: AcquisitionMode, reason: AcquisitionReason, intervalMs: Long?, probeAtMs: Long? = null) =
        assertEquals(AcquisitionPlan(mode, reason, intervalMs, probeAtMs), plan)

    /** Still since -110 s, so the pause starts at 10 s. */
    private fun pausedFrom() {
        planner.start(-120_000, battery)
        see(-115)
        state = STATIONARY
        assertEquals(SETTLING, see(-110).mode)
        assertEquals(PAUSED, see(10).mode)
    }

    private fun movingFrom() {
        planner.start(0, battery)
        see(5, speed = 1.4f)
        state = MOVING
        assertPlan(see(10, speed = 1.4f), AcquisitionMode.MOVING, AcquisitionReason.MOVING, 15_000)
    }

    @Test fun startChecksEveryFiveSecondsOrProbesOnLowBattery() {
        assertPlan(planner.start(0, 80), CHECKING, AcquisitionReason.STARTED, 5_000)
        assertPlan(planner.start(0, 15), CHECKING, AcquisitionReason.STARTED, 5_000)
        assertPlan(planner.start(0, null), CHECKING, AcquisitionReason.STARTED, 5_000)
        assertPlan(planner.start(0, 14), PROBING, AcquisitionReason.STARTED, 5_000)
    }

    @Test fun aCheckEndsWhenTheStateIsDecided() {
        movingFrom()
        state = UNKNOWN
        planner.reset()
        pausedFrom()
        assertPlan(planner.plan, PAUSED, AcquisitionReason.STATIONARY, null, 90_000)
    }

    @Test fun aKeptStateNeedsTwentySecondsOfAcceptedObservations() {
        planner.start(0, battery)
        state = STATIONARY
        tick(1)
        for (t in 2..17 step 5) assertEquals(CHECKING, see(t).mode)
        assertEquals(CHECKING, see(21).mode)
        assertEquals(CHECKING, see(40, accepted = false).mode)
        assertEquals(SETTLING, see(42).mode)
    }

    @Test fun exactlyTwentySecondsIsEnough() {
        planner.start(0, battery)
        state = STATIONARY
        tick(1)
        see(2)
        assertEquals(SETTLING, see(22).mode)
    }

    @Test fun anUndecidedCheckEndsAfterSixtySecondsAndIsNotRepeated() {
        planner.start(0, battery)
        for (t in 5..55 step 5) assertEquals(CHECKING, see(t).mode)
        assertEquals(CHECKING, tick(59.999).mode)
        assertPlan(tick(60), DEFAULT, AcquisitionReason.UNSETTLED, 30_000)
        for (t in 61..600 step 30) assertEquals(DEFAULT, see(t).mode)
    }

    @Test fun repeatedHintsDoNotExtendACheck() {
        planner.start(0, battery)
        state = MOVING
        for (t in 5..55 step 5) assertEquals(CHECKING, see(t, speed = 0.2f).mode)
        assertEquals(DEFAULT, see(60, speed = 0.2f).mode)
        assertEquals(DEFAULT, see(90, speed = 0.2f).mode)
        assertEquals(AcquisitionMode.MOVING, see(120, speed = 2f).mode)
    }

    @Test fun movingChecksAgainOnALostStateOrAPossibleStop() {
        movingFrom()
        state = UNKNOWN
        assertPlan(tick(46), CHECKING, AcquisitionReason.STATE_LOST, 5_000)
        planner.reset()
        movingFrom()
        assertEquals(AcquisitionMode.MOVING, see(25, speed = 0.51f).mode)
        assertPlan(see(40, speed = 0.5f), CHECKING, AcquisitionReason.POSSIBLE_STOP, 5_000)
    }

    @Test fun onlyValidSpeedsOfAcceptedObservationsAreHints() {
        movingFrom()
        for (speed in listOf(null, Float.NaN, -1f, Float.POSITIVE_INFINITY)) {
            assertEquals(AcquisitionMode.MOVING, see(25, speed = speed).mode)
        }
        assertEquals(AcquisitionMode.MOVING, see(40, speed = 0f, accepted = false).mode)
    }

    @Test fun defaultFollowsTheStateOnceItIsKnownWithoutAHint() {
        planner.start(0, battery)
        tick(60)
        state = STATIONARY
        assertEquals(DEFAULT, see(61, speed = 1f).mode)
        assertEquals(SETTLING, see(80, speed = 0f).mode)
    }

    @Test fun aPauseStartsAfterTwoMinutesOfStandingStill() {
        planner.start(0, battery)
        confirmedAt = 100_000
        see(5)
        state = STATIONARY
        assertPlan(see(10), SETTLING, AcquisitionReason.STATIONARY, 15_000)
        assertEquals(SETTLING, tick(129.999).mode)
        assertPlan(tick(130), PAUSED, AcquisitionReason.STATIONARY, null, 190_000)
    }

    @Test fun aHintOrALostStateWhileSettlingChecksAndStartsTheTwoMinutesAgain() {
        planner.start(0, battery)
        confirmedAt = 100_000
        see(5)
        state = STATIONARY
        see(10)
        assertPlan(see(100, speed = 0.51f), CHECKING, AcquisitionReason.POSSIBLE_START, 5_000)
        for (t in 105..120 step 5) see(t)
        assertEquals(SETTLING, see(125).mode)
        assertEquals(SETTLING, tick(224.999).mode)
        confirmedAt = 200_000
        assertEquals(PAUSED, tick(225).mode)

        planner.reset()
        state = UNKNOWN
        planner.start(0, battery)
        see(5)
        state = STATIONARY
        see(10)
        state = UNKNOWN
        assertPlan(tick(46), CHECKING, AcquisitionReason.STATE_LOST, 5_000)
    }

    @Test fun openingTheAppStartsTheTwoMinutesAgain() {
        pausedFrom()
        planner.start(60_000, battery)
        see(61)
        assertEquals(SETTLING, see(81).mode)
    }

    @Test fun settlingFollowsAStartedMovement() {
        planner.start(0, battery)
        see(5)
        state = STATIONARY
        see(10)
        state = MOVING
        assertEquals(AcquisitionMode.MOVING, see(25, speed = 2f).mode)
    }

    @Test fun theProbeIsDueNinetySecondsAfterTheConfirmedSend() {
        confirmedAt = 3_000
        pausedFrom()
        assertPlan(tick(92.999), PAUSED, AcquisitionReason.STATIONARY, null, 93_000)
        assertPlan(tick(93), PROBING, AcquisitionReason.PROBE_DUE, 5_000)
    }

    @Test fun aNewerConfirmedSendMovesTheProbe() {
        pausedFrom()
        confirmedAt = 40_000
        assertPlan(tick(95), PAUSED, AcquisitionReason.STATIONARY, null, 130_000)
    }

    @Test fun thereIsNoPauseWithoutAConfirmedSendInTime() {
        for (case in 0..2) {
            planner.reset()
            state = UNKNOWN
            confirmedAt = if (case == 0) null else 0L
            pending = case == 1
            val end = if (case == 2) 90 else 10
            planner.start((end - 130) * 1000L, battery)
            see(end - 125)
            state = STATIONARY
            assertEquals(SETTLING, see(end - 120).mode)
            assertPlan(see(end), DEFAULT, AcquisitionReason.SEND_PENDING, 30_000)
            pending = false
            confirmedAt = end * 1000L
            assertEquals(PAUSED, tick(end + 1).mode)
        }
    }

    @Test fun aPendingSendDuringAPauseOpensAProbe() {
        pausedFrom()
        pending = true
        assertPlan(tick(30), PROBING, AcquisitionReason.SEND_PENDING, 5_000)
    }

    @Test fun aPauseEndsWhenTheStateIsLost() {
        pausedFrom()
        state = UNKNOWN
        assertPlan(tick(30), CHECKING, AcquisitionReason.STATE_LOST, 5_000)
    }

    @Test fun aProbeEndsWithAnObservationAndANewerConfirmedSend() {
        pausedFrom()
        tick(90)
        assertEquals(PROBING, see(92).mode)
        confirmedAt = 93_000
        assertPlan(tick(93), PAUSED, AcquisitionReason.STATIONARY, null, 183_000)
    }

    @Test fun aConfirmedSendAloneDoesNotEndAProbe() {
        pausedFrom()
        tick(90)
        see(91, accepted = false)
        confirmedAt = 93_000
        assertEquals(PROBING, tick(94).mode)
    }

    @Test fun aProbeNoticesSpeedOrDistance() {
        pausedFrom()
        tick(90)
        assertEquals(PROBING, see(91, speed = 0.5f).mode)
        assertPlan(see(92, speed = 0.51f), CHECKING, AcquisitionReason.POSSIBLE_START, 5_000)

        fun probeAt(eastM: Double, accuracyM: Float): AcquisitionMode {
            planner.reset()
            state = UNKNOWN
            pausedFrom()
            tick(90)
            return see(92, speed = 0f, eastM = eastM, accuracyM = accuracyM).mode
        }
        assertEquals(PROBING, probeAt(49.9, 5f))
        assertEquals(CHECKING, probeAt(50.1, 5f))
        assertEquals(PROBING, probeAt(64.9, 60f))
        assertEquals(CHECKING, probeAt(65.1, 60f))
    }

    @Test fun aLateHintEndsAPause() {
        pausedFrom()
        assertEquals(SETTLING, see(12, speed = 2f).mode)
        assertEquals(CHECKING, tick(13).mode)
    }

    @Test fun aRecoveredBatteryStillNeedsTwoMinutesOfStandingStill() {
        for (probing in listOf(false, true)) {
            planner.reset()
            state = UNKNOWN
            battery = 80
            confirmedAt = 0L
            planner.start(0, battery)
            see(5)
            state = STATIONARY
            assertEquals(SETTLING, see(10).mode)
            battery = 14
            assertEquals(PAUSED, tick(20).mode)
            if (probing) {
                assertEquals(PROBING, tick(90).mode)
                see(92)
                confirmedAt = 93_000
                battery = 15
                assertPlan(tick(93), SETTLING, AcquisitionReason.STATIONARY, 15_000)
            } else {
                battery = 15
                assertPlan(tick(30), SETTLING, AcquisitionReason.STATIONARY, 15_000)
            }
            confirmedAt = 100_000
            assertEquals(PAUSED, tick(130).mode)
        }
    }

    @Test fun aProbeEndsWhenTheStateIsLost() {
        pausedFrom()
        tick(90)
        state = UNKNOWN
        assertPlan(tick(91), CHECKING, AcquisitionReason.STATE_LOST, 5_000)
    }

    @Test fun aMissedProbeStartsACheckAfterFifteenSeconds() {
        pausedFrom()
        tick(90)
        assertEquals(PROBING, tick(104.999).mode)
        assertPlan(tick(105), CHECKING, AcquisitionReason.PROBE_MISSED, 5_000)
        assertEquals("one observation does not restore trust", CHECKING, see(106).mode)
    }

    @Test fun anUnconfirmedProbeFallsBackToTheDefault() {
        pausedFrom()
        tick(90)
        pending = true
        assertEquals(PROBING, see(92).mode)
        assertEquals(PROBING, tick(104.999).mode)
        assertPlan(tick(105), DEFAULT, AcquisitionReason.SEND_PENDING, 30_000)
    }

    @Test fun lowBatteryPausesWhateverTheState() {
        for (low in listOf(0, 14)) {
            planner.reset()
            state = UNKNOWN
            battery = 80
            movingFrom()
            battery = low
            assertPlan(see(25, speed = 9f), PAUSED, AcquisitionReason.LOW_BATTERY, null, 90_000)
            assertPlan(tick(60), PAUSED, AcquisitionReason.LOW_BATTERY, null, 90_000)
            assertPlan(tick(90), PROBING, AcquisitionReason.LOW_BATTERY, 5_000)
            assertEquals(PROBING, see(92, speed = 9f).mode)
            confirmedAt = 93_000
            assertPlan(tick(93), PAUSED, AcquisitionReason.LOW_BATTERY, null, 183_000)
            confirmedAt = 0
        }
        confirmedAt = 93_000
        battery = 15
        assertPlan(tick(94), CHECKING, AcquisitionReason.STATE_LOST, 5_000)
    }

    @Test fun lowBatteryUsesTheDefaultAfterAMissedOrUnconfirmedProbe() {
        battery = 14
        planner.start(0, battery)
        confirmedAt = -10_000
        assertEquals("a probe needs an observation", PROBING, tick(1).mode)
        confirmedAt = -80_000
        assertEquals(PROBING, tick(14.999).mode)
        assertPlan(tick(15), DEFAULT, AcquisitionReason.LOW_BATTERY, 30_000)
        confirmedAt = 20_000
        assertEquals("a pause needs an observation", DEFAULT, tick(20).mode)
        assertEquals(DEFAULT, see(21, accepted = false).mode)
        assertEquals(PAUSED, see(22).mode)
    }

    @Test fun lowBatteryDoesNotPauseAfterAMissedProbeEvenWithARecentSend() {
        battery = 14
        planner.start(0, battery)
        assertPlan(tick(15), DEFAULT, AcquisitionReason.LOW_BATTERY, 30_000)
        assertEquals(DEFAULT, tick(16).mode)
        assertEquals(PAUSED, see(20).mode)
    }

    @Test fun lowBatteryWithoutAConfirmedSendNeverPauses() {
        battery = 14
        confirmedAt = null
        planner.start(0, battery)
        assertEquals(PROBING, see(1).mode)
        for (t in 2..200) assertNotNull(tick(t).intervalMs)
        assertPlan(planner.plan, DEFAULT, AcquisitionReason.LOW_BATTERY, 30_000)
    }

    @Test fun unknownBatteryIsNotLow() {
        for (value in listOf(null, -1)) {
            planner.reset()
            state = UNKNOWN
            battery = value
            movingFrom()
        }
    }

    @Test fun gapLimitFollowsTheRequestedCadence() {
        assertEquals(30_000, planner.gapLimitMs())
        planner.start(0, battery)
        assertEquals(30_000, planner.gapLimitMs())
        tick(60)
        assertEquals(50_000, planner.gapLimitMs())
        planner.reset()
        movingFrom()
        assertEquals(35_000, planner.gapLimitMs())
        state = STATIONARY
        assertEquals(SETTLING, tick(11).mode)
        assertEquals(35_000, planner.gapLimitMs())
        planner.reset()
        state = UNKNOWN
        pausedFrom()
        assertEquals(110_000, planner.gapLimitMs())
        tick(90)
        assertEquals(110_000, planner.gapLimitMs())
    }

    @Test fun resetLeavesNothingFromThePreviousShare() {
        pausedFrom()
        planner.reset()
        assertNull(planner.plan)
        state = UNKNOWN
        planner.start(0, battery)
        tick(0)
        state = STATIONARY
        assertEquals("far from the old share is no hint", SETTLING, see(1, eastM = 5_000.0).mode)
        assertEquals("the two minutes start again", SETTLING, tick(80).mode)
    }
}
