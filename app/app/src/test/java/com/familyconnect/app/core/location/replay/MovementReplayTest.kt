package com.familyconnect.app.core.location.replay

import java.io.File
import java.util.Random
import kotlin.math.cos
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementReplayTest {
    private val earthRadiusM = 6371008.8
    private val originLat = 10.0
    private val originLon = 106.0

    private fun latLon(eastM: Double, northM: Double): Pair<Double, Double> =
        (originLat + Math.toDegrees(northM / earthRadiusM)) to
            (originLon + Math.toDegrees(eastM / (earthRadiusM * cos(Math.toRadians(originLat)))))

    private fun obs(tMs: Long, eastM: Double, northM: Double = 0.0, accuracyM: Double = 5.0, speedMps: Double? = null): Observation {
        val (lat, lon) = latLon(eastM, northM)
        return Observation(tMs, lat, lon, accuracyM, speedMps)
    }

    private fun fixture(id: String, durationMs: Long, observations: List<Observation>): ReplayFixture {
        val (lat, lon) = latLon(0.0, 0.0)
        val built = ReplayFixture(
            id = id,
            durationMs = durationMs,
            truth = listOf(TruthPoint(0, lat, lon), TruthPoint(durationMs, lat, lon)),
            observations = observations,
        )
        ReplayFixtureValidator.validate(built, id)
        return built
    }

    private fun changes(fixture: ReplayFixture) = MovementReplay.replay(fixture).changes

    private fun assertChanges(fixture: ReplayFixture, vararg expected: Triple<Long, String, String>) {
        val actual = changes(fixture)
        assertEquals(actual.toString(), expected.size, actual.size)
        expected.forEachIndexed { i, (tMs, state, reason) ->
            assertEquals("tMs of ${actual[i]}", tMs, actual[i].tMs)
            assertEquals("state of ${actual[i]}", state, actual[i].state)
            assertEquals("reason of ${actual[i]}", reason, actual[i].reason)
        }
    }

    @Test fun stationaryJitterOverFiveMinutesHasAtMostOneChangeIntoStationary() {
        val random = Random(42)
        val observations = (0..60).map { i ->
            obs(i * 5000L, random.nextGaussian() * 4.0, random.nextGaussian() * 4.0, 10.0, (i % 5) * 0.1)
        }
        val actual = changes(fixture("dev-stationary-jitter", 300_000L, observations))
        assertTrue("flapping or MOVING: $actual", actual.size <= 1 && actual.none { it.state == "MOVING" })
        assertEquals(1, actual.size)
        assertChanges(fixture("dev-stationary-jitter", 300_000L, observations), Triple(25_000L, "STATIONARY", "SPEED_BELOW_EXIT"))
    }

    @Test fun stopStartWalkingDetectsStartsAndStops() {
        val observations = (0..36).map { i ->
            val t = i * 5000L
            when {
                t <= 60_000L -> obs(t, 1.4 * t / 1000.0, speedMps = 1.4)
                t <= 120_000L -> obs(t, 1.4 * 60, speedMps = 0.0)
                else -> obs(t, 1.4 * 60 + 1.4 * (t - 120_000L) / 1000.0, speedMps = 1.4)
            }
        }
        assertChanges(
            fixture("dev-stop-start", 180_000L, observations),
            Triple(15_000L, "MOVING", "SPEED_ABOVE_ENTER"),
            Triple(85_000L, "STATIONARY", "SPEED_BELOW_EXIT"),
            Triple(135_000L, "MOVING", "SPEED_ABOVE_ENTER"),
        )
    }

    @Test fun vehicleAtFifteenMetresPerSecondEntersMoving() {
        val observations = (0..12).map { i -> obs(i * 5000L, 15.0 * i * 5, speedMps = 15.0) }
        assertChanges(fixture("dev-vehicle", 60_000L, observations), Triple(15_000L, "MOVING", "SPEED_ABOVE_ENTER"))
    }

    @Test fun singleOutlierAndOutlierBurstThenRecovery() {
        val observations = mutableListOf<Observation>()
        for (t in 0L..60_000L step 5000L) observations += obs(t, 1.4 * t / 1000.0, speedMps = 1.4)
        observations += obs(65_000L, 5000.0, speedMps = 1.4)
        for (t in 70_000L..90_000L step 5000L) observations += obs(t, 1.4 * t / 1000.0, speedMps = 1.4)
        for (t in 95_000L..105_000L step 5000L) observations += obs(t, 5000.0, 5000.0, speedMps = 1.4)
        for (t in 110_000L..140_000L step 5000L) {
            observations += obs(t, 5000.0 + 1.4 * (t - 105_000L) / 1000.0, 5000.0, speedMps = 1.4)
        }
        assertChanges(
            fixture("dev-outliers", 140_000L, observations),
            Triple(15_000L, "MOVING", "SPEED_ABOVE_ENTER"),
            Triple(105_000L, "UNKNOWN", "OUTLIERS"),
            Triple(120_000L, "MOVING", "SPEED_ABOVE_ENTER"),
        )
    }

    @Test fun gapLongerThanThirtySecondsResetsThenRecovers() {
        val observations = mutableListOf<Observation>()
        for (t in 0L..40_000L step 5000L) observations += obs(t, 1.4 * t / 1000.0, speedMps = 1.4)
        for (t in 90_000L..120_000L step 5000L) observations += obs(t, 1.4 * t / 1000.0, speedMps = 1.4)
        assertChanges(
            fixture("dev-gap", 120_000L, observations),
            Triple(15_000L, "MOVING", "SPEED_ABOVE_ENTER"),
            Triple(71_000L, "UNKNOWN", "GAP"),
            Triple(105_000L, "MOVING", "SPEED_ABOVE_ENTER"),
        )
    }

    @Test fun poorAccuracyWildPositionsNeverProduceMoving() {
        val random = Random(7)
        val observations = mutableListOf<Observation>()
        for (t in 0L..30_000L step 5000L) observations += obs(t, 0.0, 0.0, 5.0, 0.0)
        for (t in 35_000L..55_000L step 5000L) {
            observations += obs(t, random.nextDouble() * 4000.0 - 2000.0, random.nextDouble() * 4000.0 - 2000.0, 150.0, 15.0)
        }
        val actual = changes(fixture("dev-poor-accuracy", 60_000L, observations))
        assertTrue("poor accuracy produced MOVING: $actual", actual.none { it.state == "MOVING" })
        assertEquals(listOf("STATIONARY"), actual.map { it.state })
    }

    @Test fun missingOsSpeedNeverProducesMoving() {
        val observations = (0..12).map { i -> obs(i * 5000L, 1.4 * i * 5, speedMps = null) }
        val actual = changes(fixture("dev-missing-speed", 60_000L, observations))
        assertTrue("missing speed produced MOVING: $actual", actual.none { it.state == "MOVING" })
        assertTrue(actual.isEmpty())
    }

    @Test fun observationsAreDownsampledToFirstInEachFiveSecondWindow() {
        val observations = (0..20).map { i -> obs(i * 1000L, 1.4 * i, speedMps = 1.4) }
        assertChanges(
            fixture("dev-downsample", 20_000L, observations),
            Triple(15_000L, "MOVING", "SPEED_ABOVE_ENTER"),
        )
    }

    @Test fun offSecondFixesExactlyThirtySecondsApartAreNotAGap() {
        fun observations(lastFixMs: Long) = listOf(501L, 5_501L, 10_501L, 15_501L, lastFixMs)
            .map { t -> obs(t, 1.4 * t / 1000.0, speedMps = 1.4) }

        val exact = changes(fixture("dev-off-second-exact", 60_000L, observations(45_501L)))
        assertTrue("unexpected GAP: $exact", exact.none { it.reason == "GAP" })
        assertChanges(
            fixture("dev-off-second-exact", 60_000L, observations(45_501L)),
            Triple(15_501L, "MOVING", "SPEED_ABOVE_ENTER"),
        )
        assertChanges(
            fixture("dev-off-second-longer", 60_000L, observations(45_502L)),
            Triple(15_501L, "MOVING", "SPEED_ABOVE_ENTER"),
            Triple(45_502L, "UNKNOWN", "GAP"),
        )
    }

    @Test fun movementReportJsonIsDeterministicAndContainsNoPathsOrWallClock() {
        val observations = (0..12).map { i -> obs(i * 5000L, 15.0 * i * 5, speedMps = 15.0) }
        val fixture = fixture("dev-json", 60_000L, observations)
        val fixtureFile = File.createTempFile("movement-fixture", ".json").apply {
            deleteOnExit()
            writeText(replayJson.encodeToString(fixture))
        }
        val out = File.createTempFile("movement-report", ".json").apply { deleteOnExit() }
        val first = MovementReplay.run(fixtureFile, out)
        val second = MovementReplay.run(fixtureFile, null)
        assertEquals(first, second)
        assertEquals(first, out.readText())
        assertEquals(MovementReplay.replay(fixture), replayJson.decodeFromString<MovementReport>(first))
        assertFalse(first.contains(fixtureFile.parentFile!!.absolutePath))
        assertFalse(first.contains(out.absolutePath))
    }
}
