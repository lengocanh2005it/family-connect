package com.familyconnect.app.core.location.replay

import java.io.File
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frozen evaluation criteria from docs/srs/04-specs-location.md (issue #100); parameters frozen in commit ebadcd0. */
class EventUpdateEvaluationTest {
    private val fixtures = File("src/test/resources/replay/fixtures")
    private val defaultConfig = File("src/test/resources/replay/config/default.json")
    private val config: ReplayConfig by lazy { replayJson.decodeFromString<ReplayConfig>(defaultConfig.readText()) }
    private val fixtureFiles: List<File> by lazy { fixtures.listFiles { file -> file.extension == "json" }.orEmpty().sorted() }

    private fun load(name: String): ReplayFixture = ReplayFixtureValidator.load(fixtures.resolve("$name.json"))

    private fun eventReport(fixture: ReplayFixture): PolicyReport =
        ReplayRunner.replay(fixture, config, "evaluation").policies.single { it.name == "event" }

    @Test fun attemptsAreAtLeastNineSecondsApartInEveryFixture() {
        assertEquals(7, fixtureFiles.size)
        for (file in fixtureFiles) {
            val fixture = load(file.nameWithoutExtension)
            val times = ReplayRunner.eventTrace(fixture, config).attemptTimesMs
            assertTrue("${fixture.id}: fewer than two attempts: $times", times.size >= 2)
            for ((a, b) in times.zipWithNext()) {
                assertTrue("${fixture.id}: attempts $a and $b are less than 9 s apart", b - a >= MIN_ATTEMPT_GAP_MS)
            }
        }
    }

    @Test fun stationaryJitterOnlySendsFirstFixOrMaxWait() {
        val decisions = eventReport(load("stationary-jitter")).decisions ?: error("event report has no decisions")
        val sends = decisions.keys.filter { it.startsWith("SEND:") || it.startsWith("RETRY:") }
        assertTrue("no sends in stationary-jitter: $decisions", sends.isNotEmpty())
        for (key in sends) {
            assertTrue("unexpected send in stationary-jitter: $key ($decisions)", key in ALLOWED_STATIONARY_SENDS)
        }
    }

    @Test fun quietFixturesHaveAnAcknowledgedSendAtLeastEveryNinetyFiveSeconds() {
        val qualifying = fixtureFiles.map { load(it.nameWithoutExtension) }
            .filter { fixture -> fixture.network.isNullOrEmpty() && hasObservationInEveryWindow(fixture) }
            .map { it.id }
        assertEquals(
            "fixtures with no network event and an observation in every 5 s window",
            listOf("stationary-jitter", "steady-travel", "stop-start", "turn"),
            qualifying.sorted(),
        )
        for (name in qualifying) {
            val fixture = load(name)
            val acks = ReplayRunner.eventTrace(fixture, config).acknowledgedTimesMs
            assertTrue("$name: no acknowledged send", acks.isNotEmpty())
            for ((a, b) in acks.zipWithNext()) {
                assertTrue("$name: acknowledged sends $a and $b are more than 95 s apart", b - a <= MAX_ACK_GAP_MS)
            }
            val lastObservationMs = fixture.observations.filter { it.tMs <= fixture.durationMs }.maxOf { it.tMs }
            assertTrue(
                "$name: last acknowledged send at ${acks.last()} is more than 95 s before the last observation at $lastObservationMs",
                lastObservationMs - acks.last() <= MAX_ACK_GAP_MS,
            )
        }
    }

    @Test fun reportTableForAllFixturesAndPolicies() {
        println("fixture | policy | attempted | failedSends | errMedM | errP95M | ageMedS | ageP95S | ageMaxS | unknownS | noUsableS | decisions")
        for (file in fixtureFiles) {
            val fixture = load(file.nameWithoutExtension)
            val report = ReplayRunner.replay(fixture, config, "evaluation")
            assertEquals(listOf("fixed", "adaptive", "event"), report.policies.map { it.name })
            for (policy in report.policies) {
                val decisions = policy.decisions?.entries?.joinToString(",") { "${it.key}=${it.value}" } ?: "-"
                println(
                    listOf(
                        fixture.id,
                        policy.name,
                        policy.attempted,
                        policy.failedSends,
                        policy.positionErrorM?.median ?: "-",
                        policy.positionErrorM?.p95 ?: "-",
                        policy.captureAgeS?.median ?: "-",
                        policy.captureAgeS?.p95 ?: "-",
                        policy.captureAgeS?.max ?: "-",
                        policy.unknownSeconds,
                        policy.noUsableInformationSeconds,
                        decisions,
                    ).joinToString(" | "),
                )
            }
        }
    }

    private fun hasObservationInEveryWindow(fixture: ReplayFixture): Boolean {
        var start = 0L
        while (start <= fixture.durationMs) {
            val end = start + WINDOW_MS
            if (fixture.observations.none { it.tMs >= start && it.tMs < end && it.tMs <= fixture.durationMs }) return false
            start += WINDOW_MS
        }
        return true
    }

    private companion object {
        const val MIN_ATTEMPT_GAP_MS = 9_000L
        const val MAX_ACK_GAP_MS = 95_000L
        const val WINDOW_MS = 5_000L
        val ALLOWED_STATIONARY_SENDS = setOf("SEND:FIRST_FIX", "SEND:MAX_WAIT")
    }
}
