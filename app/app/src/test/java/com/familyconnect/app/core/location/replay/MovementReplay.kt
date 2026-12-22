package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.MovementEstimator
import com.familyconnect.app.core.location.MovementObservation
import com.familyconnect.app.core.location.MovementReading
import com.familyconnect.app.core.location.MovementReason
import com.familyconnect.app.core.location.MovementState
import java.io.File
import kotlinx.serialization.encodeToString

internal object MovementReplay {
    private const val OBSERVATION_WINDOW_MS = 5_000L
    private const val READING_STEP_MS = 1_000L

    fun run(fixtureFile: File, outFile: File?): String {
        val fixture = ReplayFixtureValidator.load(fixtureFile)
        val json = replayJson.encodeToString(replay(fixture)) + "\n"
        outFile?.apply {
            parentFile?.mkdirs()
            writeText(json)
        }
        return json
    }

    fun replay(fixture: ReplayFixture): MovementReport =
        MovementReport(1, fixture.id, stateChanges(fixture))

    fun stateChanges(fixture: ReplayFixture): List<MovementStateChange> {
        val selected = firstObservationPerWindow(fixture.observations).filter { it.tMs <= fixture.durationMs }
        var replayMs = 0L
        val estimator = MovementEstimator { replayMs }
        val changes = mutableListOf<MovementStateChange>()
        var state = MovementState.UNKNOWN
        var reason = MovementReason.NOT_ENOUGH_EVIDENCE
        fun record(tMs: Long, reading: MovementReading) {
            if (reading.state != state || reading.reason != reason) {
                state = reading.state
                reason = reading.reason
                changes += MovementStateChange(tMs, state.name, reason.name)
            }
        }
        var next = 0
        var tick = 0L
        while (next < selected.size || tick <= fixture.durationMs) {
            val observation = selected.getOrNull(next)
            if (observation != null && (tick > fixture.durationMs || observation.tMs <= tick)) {
                replayMs = observation.tMs
                record(observation.tMs, estimator.observe(observation.toMovementObservation()))
                next++
            } else {
                replayMs = tick
                record(tick, estimator.reading())
                tick += READING_STEP_MS
            }
        }
        return changes
    }

    private fun firstObservationPerWindow(observations: List<Observation>): List<Observation> {
        val selected = mutableListOf<Observation>()
        var lastWindow: Long? = null
        for (observation in observations) {
            val window = observation.tMs / OBSERVATION_WINDOW_MS
            if (window != lastWindow) {
                selected += observation
                lastWindow = window
            }
        }
        return selected
    }

    private fun Observation.toMovementObservation() = MovementObservation(
        elapsedMs = tMs,
        latitude = lat,
        longitude = lon,
        accuracyM = accuracyM.toFloat(),
        speedMps = speedMps?.toFloat(),
    )
}
