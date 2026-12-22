package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AcquisitionMode
import com.familyconnect.app.core.location.MovementState
import com.familyconnect.app.core.location.replay.JourneyScenarios.Leg
import com.familyconnect.app.core.location.replay.JourneyScenarios.cityDriveLegs
import com.familyconnect.app.core.location.replay.JourneyScenarios.movingFixture
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frozen criteria of evaluation run 2 from docs/srs/04-specs-location.md (issue #101); frozen in commit 8d3ed23. */
class AcquisitionEvaluationTest {
    private class Run(val id: String, val legs: List<Leg>, val journey: ReplayFixture) {
        val adaptive = ClosedLoopSimulation.run(journey, adaptive = true)
        val fixed = ClosedLoopSimulation.run(journey, adaptive = false)
    }

    private fun restLegs(seed: Long, speedMps: Double): List<Leg> {
        val random = Random(seed)
        return (1..3).flatMap {
            listOf(Leg((180 + random.nextInt(91)) * 1000L, 0.0, 0.0), Leg(180_000, speedMps, 90.0))
        } + Leg(180_000, 0.0, 0.0)
    }

    private fun runs(id: String): List<Run> = (11L..20L).map { seed ->
        val legs = when (id) {
            "still" -> listOf(Leg(900_000, 0.0, 0.0))
            "walk-rest" -> restLegs(seed, 1.4)
            "drive-rest" -> restLegs(seed, 10.0)
            else -> cityDriveLegs(seed)
        }
        val driving = id == "drive-rest" || id == "city-drive"
        val journey = movingFixture(
            "$id-$seed", seed, legs,
            accuracyM = if (driving) 8.0 else 10.0, sigmaM = 4.0, speedNoiseMps = if (driving) 0.4 else 0.2,
        )
        Run(id, legs, journey)
    }

    private val all: Map<String, List<Run>> by lazy {
        listOf("still", "walk-rest", "drive-rest", "city-drive").associateWith(::runs)
    }

    /** Seconds from each start (or stop) of movement until the estimator reports it; null when it never does. */
    private fun detectionSeconds(run: Run, result: ClosedLoopResult, target: MovementState): List<Double?> {
        var t = 0L
        val times = mutableListOf<Double?>()
        run.legs.forEachIndexed { i, leg ->
            val moving = leg.speedMps > 0
            val changed = i > 0 && (run.legs[i - 1].speedMps > 0) != moving
            if (changed && moving == (target == MovementState.MOVING)) {
                val end = t + leg.durationMs
                val atStart = result.states.last { it.first <= t }.second
                val at = if (atStart == target) t else result.states.firstOrNull { it.first in t..end && it.second == target }?.first
                times += at?.let { (it - t) / 1000.0 }
            }
            t += leg.durationMs
        }
        return times
    }

    @Test fun aPauseNeverLastsPastNinetySecondsAfterTheConfirmedSend() {
        for (run in all.values.flatten()) {
            var paused = 0
            run.adaptive.plans.zipWithNext().filter { it.first.second.mode == AcquisitionMode.PAUSED }.forEach { (plan, next) ->
                paused++
                val confirmed = run.adaptive.confirmedMs.last { it <= plan.first }
                assertTrue("${run.journey.id}: paused until ${next.first}, confirmed at $confirmed", next.first - confirmed <= 90_000)
            }
            if (run.id != "city-drive") assertTrue("${run.journey.id} never paused", paused > 0)
        }
    }

    @Test fun confirmedSendsAreAtMostOneHundredAndTenSecondsApart() {
        for (run in all.values.flatten()) {
            val times = run.adaptive.confirmedMs + run.journey.durationMs
            val gap = times.zipWithNext { a, b -> b - a }.max()
            assertTrue("${run.journey.id}: $gap ms", gap <= 110_000)
        }
    }

    @Test fun everyStartIsReportedWithinOneHundredAndTwentySeconds() {
        for (run in all.getValue("walk-rest") + all.getValue("drive-rest")) {
            val times = detectionSeconds(run, run.adaptive, MovementState.MOVING)
            assertEquals(3, times.size)
            assertTrue("${run.journey.id}: $times", times.all { it != null && it <= 120.0 })
        }
    }

    @Test fun stopsAreReportedAtMostFifteenSecondsLaterThanWithFixedAcquisition() {
        for (id in listOf("walk-rest", "drive-rest")) {
            fun median(pick: (Run) -> ClosedLoopResult): Double {
                val times = all.getValue(id).flatMap { detectionSeconds(it, pick(it), MovementState.STATIONARY) }
                assertEquals(30, times.size)
                return ReplayRunner.percentile(times.map { it ?: Double.POSITIVE_INFINITY }, 0.5)
            }
            val adaptive = median { it.adaptive }
            val fixed = median { it.fixed }
            assertTrue("$id: $adaptive s, fixed 5 s: $fixed s", adaptive <= fixed + 15.0)
        }
    }

    @Test fun cityDriveErrorStaysCloseToFixedAcquisition() {
        fun meanP95(pick: (Run) -> ClosedLoopResult) = all.getValue("city-drive").map { pick(it).positionErrorM!!.p95 }.average()
        val adaptive = meanP95 { it.adaptive }
        val fixed = meanP95 { it.fixed }
        assertTrue("$adaptive m, fixed 5 s: $fixed m", adaptive <= 1.25 * fixed)
    }

    @Test fun reportTable() {
        println("journey | acquisition | received | usable | requestedS | attempted | errMedM | errP95M | start med/max S | stop med/max S")
        fun row(id: String, name: String, results: List<ClosedLoopResult>, start: List<Double?>, stop: List<Double?>) {
            fun mean(of: (ClosedLoopResult) -> Number) = ReplayRunner.round(results.map { of(it).toDouble() }.average())
            fun detection(times: List<Double?>): String {
                val known = times.filterNotNull()
                val missed = times.size - known.size
                if (times.isEmpty()) return "-"
                return "${ReplayRunner.percentile(known, 0.5)}/${known.maxOrNull()}" + if (missed > 0) " (missed $missed of ${times.size})" else ""
            }
            println(
                listOf(
                    id, name, mean { it.receivedMs.size }, mean { it.usable }, mean { it.requestedSeconds }, mean { it.attemptedMs.size },
                    mean { it.positionErrorM!!.median }, mean { it.positionErrorM!!.p95 }, detection(start), detection(stop),
                ).joinToString(" | "),
            )
        }
        for ((id, runs) in all) {
            for (name in listOf("5 s", "adaptive")) {
                val pick = { run: Run -> if (name == "5 s") run.fixed else run.adaptive }
                row(
                    id, name, runs.map(pick),
                    runs.flatMap { detectionSeconds(it, pick(it), MovementState.MOVING) },
                    runs.flatMap { detectionSeconds(it, pick(it), MovementState.STATIONARY) },
                )
            }
        }
        val walk = listOf(Leg(200_000, 0.0, 0.0), Leg(400_000, 1.4, 90.0))
        val others = listOf(
            movingFixture(
                "drive-outage", 1, cityDriveLegs(1), 8.0, 4.0, 0.4,
                network = listOf(NetworkEvent(NetworkEventType.OUTAGE, 150_000, 195_000)),
            ),
            movingFixture("drive-gap", 1, cityDriveLegs(1), 8.0, 4.0, 0.4, missingFromMs = 200_000, missingToMs = 240_000),
            movingFixture("walk-low-battery", 1, walk, 10.0, 4.0, 0.2).copy(battery = listOf(BatteryEntry(0, 10))),
        ) + File("src/test/resources/replay/fixtures").listFiles { file -> file.extension == "json" }.orEmpty().sorted()
            .map(ReplayFixtureValidator::load)
        assertEquals(10, others.size)
        for (journey in others) {
            row(journey.id, "5 s", listOf(ClosedLoopSimulation.run(journey, adaptive = false)), emptyList(), emptyList())
            row(journey.id, "adaptive", listOf(ClosedLoopSimulation.run(journey, adaptive = true)), emptyList(), emptyList())
        }
    }
}
