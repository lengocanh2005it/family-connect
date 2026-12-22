package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.MovementState
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frozen evaluation criteria from docs/srs/04-specs-location.md; parameters frozen in commit 7cdad18. */
class MovementEvaluationTest {
    private val fixtures = File("src/test/resources/replay/fixtures")

    private fun load(name: String): ReplayFixture = ReplayFixtureValidator.load(fixtures.resolve("$name.json"))

    private fun stateChanges(name: String): List<MovementStateChange> =
        MovementReplay.replay(load(name)).changes

    private fun stateAt(changes: List<MovementStateChange>, tMs: Long): String =
        changes.lastOrNull { it.tMs <= tMs }?.state ?: MovementState.UNKNOWN.name

    @Test fun stationaryJitterNeverEntersMoving() {
        val changes = stateChanges("stationary-jitter")
        println("stationary-jitter: $changes")
        assertFalse("stationary-jitter entered MOVING: $changes", changes.any { it.state == MovementState.MOVING.name })
    }

    @Test fun stopStartDetectsEveryStartAndStop() {
        val fixture = load("stop-start")
        val changes = MovementReplay.replay(fixture).changes
        println("stop-start: $changes")
        val movingIntervals = fixture.truth.zipWithNext()
            .filter { (a, b) -> a.lat != b.lat || a.lon != b.lon }
            .map { (a, b) -> a.tMs..b.tMs }
        val starts = movingIntervals.map { it.first }
        // A moving interval that ends at durationMs has no observations after it, so it has no observable stop.
        val stops = movingIntervals.map { it.last }.filter { it < fixture.durationMs }
        assertTrue("no starts derived from truth", starts.isNotEmpty())
        assertTrue("no stops derived from truth", stops.isNotEmpty())
        for (start in starts) {
            val detected = stateAt(changes, start) == MovementState.MOVING.name ||
                changes.any { it.state == MovementState.MOVING.name && it.tMs > start && it.tMs <= start + START_LIMIT_MS }
            assertTrue("start at $start not detected within 20 s: $changes", detected)
        }
        for (stop in stops) {
            val detected = stateAt(changes, stop) == MovementState.STATIONARY.name ||
                changes.any { it.state == MovementState.STATIONARY.name && it.tMs > stop && it.tMs <= stop + STOP_LIMIT_MS }
            assertTrue("stop at $stop not detected within 30 s: $changes", detected)
        }
    }

    @Test fun remainingFixturesAreReportedWithoutAssertions() {
        for (name in listOf("missing-fixes", "outage-delay", "stationary-offset", "steady-travel", "turn")) {
            println("$name: ${stateChanges(name)}")
        }
    }

    private companion object {
        const val START_LIMIT_MS = 20_000L
        const val STOP_LIMIT_MS = 30_000L
    }
}
