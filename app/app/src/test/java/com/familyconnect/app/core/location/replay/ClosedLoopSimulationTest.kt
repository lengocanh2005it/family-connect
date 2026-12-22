package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AcquisitionMode
import com.familyconnect.app.core.location.AcquisitionReason
import com.familyconnect.app.core.location.replay.JourneyScenarios.Leg
import com.familyconnect.app.core.location.replay.JourneyScenarios.movingFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosedLoopSimulationTest {
    private fun still(network: List<NetworkEvent>? = null, missingFromMs: Long? = null, missingToMs: Long? = null) = movingFixture(
        "still", 1, listOf(Leg(300_000, 0.0, 0.0)), accuracyM = 5.0, sigmaM = 0.0, speedNoiseMps = 0.0,
        network = network, missingFromMs = missingFromMs, missingToMs = missingToMs,
    )

    private fun ClosedLoopResult.modes() = plans.map { (tMs, plan) -> tMs / 1000 to plan.mode }.distinct()

    @Test fun fixedAcquisitionReceivesOneObservationEveryFiveSeconds() {
        val result = ClosedLoopSimulation.run(still(), adaptive = false)
        assertEquals((3_000L..300_000L step 5_000L).toList(), result.receivedMs)
        assertEquals(result.receivedMs.size, result.usable)
        assertEquals(301, result.requestedSeconds)
        assertEquals(emptyList<Any>(), result.plans)
        // First fix, then the first observation at least 89 s after each confirmed send.
        assertEquals(listOf(4_000L, 94_000L, 184_000L, 274_000L), result.confirmedMs)
    }

    @Test fun aStillJourneyPausesAndSendsEveryProbe() {
        val result = ClosedLoopSimulation.run(still(), adaptive = true)
        assertEquals(
            listOf(
                0L to AcquisitionMode.CHECKING,
                28L to AcquisitionMode.SETTLING,
                148L to AcquisitionMode.PAUSED,
                197L to AcquisitionMode.PROBING,
                201L to AcquisitionMode.PAUSED,
                291L to AcquisitionMode.PROBING,
                295L to AcquisitionMode.PAUSED,
            ),
            result.modes(),
        )
        val checking = (3L..28L step 5).toList()
        val settling = (31L..136L step 15).toList()
        assertEquals(checking + settling + listOf(200L, 294L), result.receivedMs.map { it / 1000 })
        // First fix, the first observation at least 89 s later, then one send per probe.
        assertEquals(listOf(4L, 107L, 201L, 295L), result.confirmedMs.map { it / 1000 })
        assertEquals(148 + 2 * 4, result.requestedSeconds)
    }

    @Test fun aFailedProbeSendDoesNotStartAnotherPauseUntilItIsConfirmed() {
        val result = ClosedLoopSimulation.run(still(listOf(NetworkEvent(NetworkEventType.OUTAGE, 190_000, 250_000))), adaptive = true)
        val afterProbe = result.plans.filter { it.first >= 197_000 }
        val resumed = afterProbe.first { it.second.mode == AcquisitionMode.PAUSED }.first
        val confirmed = result.confirmedMs.first { it > 190_000 }
        assertTrue("paused at $resumed before the send at $confirmed", resumed >= confirmed)
        assertTrue(afterProbe.any { it.second.reason == AcquisitionReason.SEND_PENDING })
        assertTrue("confirmed at $confirmed, outage ended at 250 s", confirmed in 250_000..285_000)
    }

    @Test fun aProbeWithoutFixesLeadsToOneCheckAndThenTheDefault() {
        val result = ClosedLoopSimulation.run(still(missingFromMs = 190_000, missingToMs = 290_000), adaptive = true)
        assertEquals(
            listOf(
                197L to AcquisitionReason.PROBE_DUE,
                212L to AcquisitionReason.PROBE_MISSED,
                272L to AcquisitionReason.UNSETTLED,
            ),
            result.plans.map { it.first / 1000 to it.second.reason }.filter { it.first in 190..289 },
        )
        assertTrue(result.receivedMs.none { it in 190_000 until 290_000 })
    }
}
