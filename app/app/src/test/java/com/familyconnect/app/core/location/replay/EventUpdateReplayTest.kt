package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.EventUpdateConfig
import kotlin.math.cos
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventUpdateReplayTest {
    private val originLat = 10.0
    private val originLon = 106.0
    private val eventOnly = ReplayConfig(policies = listOf(PolicyConfig("event")))
    private val encodeAll = Json {
        encodeDefaults = true
        allowSpecialFloatingPointValues = true
    }

    private fun latLon(eastM: Double, northM: Double): Pair<Double, Double> =
        (originLat + Math.toDegrees(northM / 6371008.8)) to
            (originLon + Math.toDegrees(eastM / (6371008.8 * cos(Math.toRadians(originLat)))))

    private fun stationaryFixture(id: String, durationMs: Long, network: List<NetworkEvent>? = null): ReplayFixture {
        val (lat, lon) = latLon(0.0, 0.0)
        return ReplayFixture(
            id = id,
            durationMs = durationMs,
            truth = listOf(TruthPoint(0, lat, lon), TruthPoint(durationMs, lat, lon)),
            observations = (0..durationMs / 1000).map { Observation(it * 1000L, lat, lon, 5.0, 0.0) },
            network = network,
        )
    }

    private fun replay(fixture: ReplayFixture, eventConfig: EventUpdateConfig = EventUpdateConfig()): PolicyReport =
        ReplayRunner.replay(fixture, eventOnly, fixture.id, eventConfig).policies.single()

    @Test fun firstFixIsSentAtZeroAndReportIsDeterministic() {
        val fixture = stationaryFixture("first-fix", 20_000)
        val report = replay(fixture)
        assertEquals(1, report.attempted)
        assertEquals(1, report.delivered)
        assertEquals(0, report.failedSends)
        assertEquals(0, report.lost)
        assertEquals(EventUpdateConfig(), report.parameters)
        assertEquals(
            mapOf("SEND:FIRST_FIX" to 1, "HOLD:MIN_SPACING" to 1, "HOLD:NO_CHANGE" to 3),
            report.decisions,
        )
        val trace = ReplayRunner.eventTrace(fixture, eventOnly)
        assertEquals(listOf(0L), trace.attemptTimesMs)
        assertEquals(listOf(0L), trace.acknowledgedTimesMs)
        val first = encodeAll.encodeToString(ReplayRunner.replay(fixture, eventOnly, fixture.id))
        val second = encodeAll.encodeToString(ReplayRunner.replay(fixture, eventOnly, fixture.id))
        assertEquals(first, second)
        assertTrue(first.contains("\"parameters\""))
        assertTrue(first.contains("\"decisions\""))
    }

    @Test fun stationaryJourneySendsOnlyFirstFixAndMaxWait() {
        val fixture = stationaryFixture("stationary", 300_000)
        val report = replay(fixture)
        assertEquals(4, report.attempted)
        assertEquals(4, report.delivered)
        assertEquals(0, report.failedSends)
        assertEquals(0, report.lost)
        assertEquals(0.0, report.positionErrorM!!.median, 0.0)
        assertEquals(
            mapOf("SEND:FIRST_FIX" to 1, "SEND:MAX_WAIT" to 3, "HOLD:MIN_SPACING" to 4, "HOLD:NO_CHANGE" to 53),
            report.decisions,
        )
        val trace = ReplayRunner.eventTrace(fixture, eventOnly)
        assertEquals(listOf(0L, 90_000L, 180_000L, 270_000L), trace.attemptTimesMs)
        assertEquals(listOf(0L, 90_000L, 180_000L, 270_000L), trace.acknowledgedTimesMs)
    }

    @Test fun outageRetriesSameSampleThenSendsANewerOneAfterThirtySeconds() {
        val shortOutage = stationaryFixture("outage-short", 60_000, listOf(NetworkEvent(NetworkEventType.OUTAGE, 0, 10_000)))
        val retried = replay(shortOutage)
        assertEquals(2, retried.attempted)
        assertEquals(1, retried.failedSends)
        assertEquals(1, retried.delivered)
        assertEquals(60.0, retried.captureAgeS!!.max, 0.0)
        assertEquals(
            mapOf("SEND:FIRST_FIX" to 1, "RETRY:RETRY" to 1, "HOLD:MIN_SPACING" to 3, "HOLD:NO_CHANGE" to 8),
            retried.decisions,
        )
        assertEquals(listOf(0L, 15_000L), ReplayRunner.eventTrace(shortOutage, eventOnly).attemptTimesMs)
        assertEquals(listOf(15_000L), ReplayRunner.eventTrace(shortOutage, eventOnly).acknowledgedTimesMs)

        val longOutage = stationaryFixture("outage-long", 60_000, listOf(NetworkEvent(NetworkEventType.OUTAGE, 0, 20_000)))
        val resent = replay(longOutage)
        assertEquals(3, resent.attempted)
        assertEquals(2, resent.failedSends)
        assertEquals(1, resent.delivered)
        assertEquals(30.0, resent.unknownSeconds, 0.0)
        assertEquals(30.0, resent.captureAgeS!!.max, 0.0)
        assertEquals(listOf(0L, 15_000L, 30_000L), ReplayRunner.eventTrace(longOutage, eventOnly).attemptTimesMs)
        assertEquals(listOf(30_000L), ReplayRunner.eventTrace(longOutage, eventOnly).acknowledgedTimesMs)
        assertEquals(
            mapOf("SEND:FIRST_FIX" to 2, "RETRY:RETRY" to 1, "HOLD:MIN_SPACING" to 5, "HOLD:NO_CHANGE" to 5),
            resent.decisions,
        )
    }

    @Test fun lossyWindowCountsAsAcknowledged() {
        val fixture = stationaryFixture("lossy", 120_000, listOf(NetworkEvent(NetworkEventType.LOSS, 0, 10_000)))
        val report = replay(fixture)
        assertEquals(2, report.attempted)
        assertEquals(1, report.lost)
        assertEquals(0, report.failedSends)
        assertEquals(1, report.delivered)
        assertEquals(90.0, report.unknownSeconds, 0.0)
        assertEquals(30.0, report.captureAgeS!!.max, 0.0)
        assertEquals(listOf(0L, 90_000L), ReplayRunner.eventTrace(fixture, eventOnly).acknowledgedTimesMs)
        assertEquals(
            mapOf("SEND:FIRST_FIX" to 1, "SEND:MAX_WAIT" to 1, "HOLD:MIN_SPACING" to 2, "HOLD:NO_CHANGE" to 21),
            report.decisions,
        )
    }

    @Test fun parametersAndDecisionsAreAbsentForFixedAndAdaptive() {
        val fixture = stationaryFixture("plain", 10_000)
        val plain = encodeAll.encodeToString(
            ReplayRunner.replay(fixture, ReplayConfig(policies = listOf(PolicyConfig("fixed"), PolicyConfig("adaptive"))), fixture.id),
        )
        assertFalse(plain.contains("parameters"))
        assertFalse(plain.contains("decisions"))
    }
}
