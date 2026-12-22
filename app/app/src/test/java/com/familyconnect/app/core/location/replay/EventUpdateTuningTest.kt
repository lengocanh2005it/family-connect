package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.EventUpdateConfig
import com.familyconnect.app.core.location.replay.JourneyScenarios.Leg
import com.familyconnect.app.core.location.replay.JourneyScenarios.cityDriveLegs
import com.familyconnect.app.core.location.replay.JourneyScenarios.latLon
import com.familyconnect.app.core.location.replay.JourneyScenarios.movingFixture
import java.util.Random
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventUpdateTuningTest {
    private fun constantSpeedTurnLegs(seed: Long, speedMps: Double, minSeconds: Int, maxSeconds: Int): List<Leg> {
        val random = Random(seed)
        val legs = mutableListOf<Leg>()
        var t = 0L
        var heading = 0.0
        while (t < 600_000L) {
            val turn = if (random.nextBoolean()) 90.0 else -90.0
            heading = (heading + turn + 360.0) % 360.0
            var duration = (minSeconds + random.nextInt(maxSeconds - minSeconds + 1)) * 1000L
            if (t + duration > 600_000L) duration = 600_000L - t
            legs += Leg(duration, speedMps, heading)
            t += duration
        }
        return legs
    }

    private fun indoorStationaryFixture(): ReplayFixture {
        val random = Random(404)
        val raw = mutableListOf<Pair<Double, Double>>()
        var east = 0.0
        var north = 0.0
        for (i in 0..600) {
            east = 0.98 * east + random.nextGaussian()
            north = 0.98 * north + random.nextGaussian()
            raw += east to north
        }
        val scale = 25.0 / raw.maxOf { hypot(it.first, it.second) }
        val (lat, lon) = latLon(0.0, 0.0)
        val observations = raw.mapIndexed { i, (e, n) ->
            val (obsLat, obsLon) = latLon(e * scale, n * scale)
            Observation(i * 1000L, obsLat, obsLon, 30.0, random.nextDouble() * 0.4)
        }
        return ReplayFixture(
            id = "dev-indoor-stationary",
            durationMs = 600_000L,
            truth = listOf(TruthPoint(0, lat, lon), TruthPoint(600_000L, lat, lon)),
            observations = observations,
        )
    }

    private fun developmentScenarios(): List<ReplayFixture> = listOf(
        movingFixture("dev-city-drive", 101, cityDriveLegs(101), accuracyM = 8.0, sigmaM = 4.0, speedNoiseMps = 0.4),
        movingFixture("dev-walk-turns", 102, constantSpeedTurnLegs(102, 1.4, 60, 90), accuracyM = 10.0, sigmaM = 4.0, speedNoiseMps = 0.2),
        movingFixture("dev-jog-turns", 103, constantSpeedTurnLegs(103, 2.8, 30, 60), accuracyM = 8.0, sigmaM = 4.0, speedNoiseMps = 0.3),
        indoorStationaryFixture(),
        movingFixture(
            "dev-drive-outage", 104, cityDriveLegs(104), accuracyM = 8.0, sigmaM = 4.0, speedNoiseMps = 0.4,
            network = listOf(
                NetworkEvent(NetworkEventType.OUTAGE, 150_000, 195_000),
                NetworkEvent(NetworkEventType.OUTAGE, 450_000, 570_000),
            ),
        ),
        movingFixture(
            "dev-drive-gap", 105, cityDriveLegs(105), accuracyM = 8.0, sigmaM = 4.0, speedNoiseMps = 0.4,
            missingFromMs = 200_000, missingToMs = 240_000,
        ),
    )

    @Test fun developmentScenariosAreValid() {
        val scenarios = developmentScenarios()
        assertEquals(6, scenarios.size)
        for (scenario in scenarios) ReplayFixtureValidator.validate(scenario, scenario.id)
    }

    @Test fun tuningRuleMatchesConfiguredValues() {
        val scenarios = developmentScenarios()
        val initial = EventUpdateConfig()
        val candidates = listOf(
            "distance 30" to initial.copy(movedM = 30.0),
            "distance 75" to initial.copy(movedM = 75.0),
            "turn 30" to initial.copy(turnDeg = 30.0),
            "turn 60" to initial.copy(turnDeg = 60.0),
            "spacing 15" to initial.copy(minSpacingMs = 15_000),
        )
        val eventConfig = ReplayConfig(policies = listOf(PolicyConfig("event")))
        val fixedConfig = ReplayConfig(policies = listOf(PolicyConfig("fixed")))
        val adaptiveConfig = ReplayConfig(policies = listOf(PolicyConfig("adaptive")))
        val reports = mutableMapOf<String, MutableMap<String, PolicyReport>>()
        for (scenario in scenarios) {
            val byName = mutableMapOf<String, PolicyReport>()
            byName["initial"] = ReplayRunner.replay(scenario, eventConfig, scenario.id, initial).policies.single()
            for ((name, candidate) in candidates) {
                byName[name] = ReplayRunner.replay(scenario, eventConfig, scenario.id, candidate).policies.single()
            }
            byName["fixed"] = ReplayRunner.replay(scenario, fixedConfig, scenario.id).policies.single()
            byName["adaptive"] = ReplayRunner.replay(scenario, adaptiveConfig, scenario.id).policies.single()
            reports[scenario.id] = byName
        }

        println("scenario | candidate | attempted | medianM | p95M | turned")
        val order = listOf("initial", "fixed", "adaptive") + candidates.map { it.first }
        for (scenario in scenarios) {
            val byName = reports.getValue(scenario.id)
            for (name in order) {
                val report = byName.getValue(name)
                val turned = report.decisions?.get("SEND:TURNED")?.toString() ?: "-"
                println("${scenario.id} | $name | ${report.attempted} | ${report.positionErrorM?.median} | ${report.positionErrorM?.p95} | $turned")
            }
        }

        val replacing = mutableListOf<String>()
        for ((name, candidate) in candidates) {
            var noWorse = true
            var betterSomewhere = false
            for (scenario in scenarios) {
                val base = reports.getValue(scenario.id).getValue("initial")
                val trial = reports.getValue(scenario.id).getValue(name)
                val baseP95 = base.positionErrorM?.p95 ?: Double.POSITIVE_INFINITY
                val trialP95 = trial.positionErrorM?.p95 ?: Double.POSITIVE_INFINITY
                if (trial.attempted > base.attempted || trialP95 > baseP95) noWorse = false
                if (trial.attempted < base.attempted || trialP95 < baseP95) betterSomewhere = true
            }
            val replace = noWorse && betterSomewhere && candidate != initial
            if (replace) replacing += name
            println("candidate $name: noWorse=$noWorse betterSomewhere=$betterSomewhere -> ${if (replace) "REPLACE" else "keep initial"}")
        }
        assertTrue("candidates that should replace the configured value: $replacing", replacing.isEmpty())
    }
}
