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
                28L to AcquisitionMode.PAUSED,
                94L to AcquisitionMode.PROBING,
                98L to AcquisitionMode.PAUSED,
                188L to AcquisitionMode.PROBING,
                192L to AcquisitionMode.PAUSED,
                282L to AcquisitionMode.PROBING,
                286L to AcquisitionMode.PAUSED,
            ),
            result.modes(),
        )
        assertEquals(listOf(3L, 8L, 13L, 18L, 23L, 28L, 97L, 191L, 285L), result.receivedMs.map { it / 1000 })
        assertEquals(listOf(4L, 98L, 192L, 286L), result.confirmedMs.map { it / 1000 })
        assertEquals(28 + 3 * 4, result.requestedSeconds)
    }

    @Test fun aFailedProbeSendDoesNotStartAnotherPauseUntilItIsConfirmed() {
        val result = ClosedLoopSimulation.run(still(listOf(NetworkEvent(NetworkEventType.OUTAGE, 90_000, 150_000))), adaptive = true)
        val afterProbe = result.plans.filter { it.first >= 94_000 }
        val resumed = afterProbe.first { it.second.mode == AcquisitionMode.PAUSED }.first
        val confirmed = result.confirmedMs.first { it > 90_000 }
        assertTrue("paused at $resumed before the send at $confirmed", resumed >= confirmed)
        assertTrue(afterProbe.any { it.second.reason == AcquisitionReason.SEND_PENDING })
        assertTrue("confirmed at $confirmed, outage ended at 150 s", confirmed in 150_000..185_000)
    }

    @Test fun aProbeWithoutFixesLeadsToOneCheckAndThenTheDefault() {
        val result = ClosedLoopSimulation.run(still(missingFromMs = 90_000, missingToMs = 280_000), adaptive = true)
        assertEquals(
            listOf(
                94L to AcquisitionReason.PROBE_DUE,
                109L to AcquisitionReason.PROBE_MISSED,
                169L to AcquisitionReason.UNSETTLED,
            ),
            result.plans.map { it.first / 1000 to it.second.reason }.filter { it.first in 90..279 },
        )
        assertTrue(result.receivedMs.none { it in 90_000 until 280_000 })
    }
}
