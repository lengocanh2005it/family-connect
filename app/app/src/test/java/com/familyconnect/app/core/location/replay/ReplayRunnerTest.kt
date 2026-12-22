package com.familyconnect.app.core.location.replay

import java.io.File
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayRunnerTest {
    private val fixtures = File("src/test/resources/replay/fixtures")
    private val configs = File("src/test/resources/replay/config")
    private val stationary = fixtures.resolve("stationary-offset.json")
    private val fixedOnly = configs.resolve("fixed-only.json")
    private val defaultConfig = configs.resolve("default.json")

    private fun run(fixture: File, config: File): String =
        ReplayRunner.run(fixture, config, null)

    @Test fun sameInputsGiveByteIdenticalReports() {
        assertEquals(run(stationary, defaultConfig), run(stationary, defaultConfig))
    }

    @Test fun stationaryOffsetMatchesGoldenReport() {
        val golden = File("src/test/resources/replay/golden/stationary-offset.fixed-only.report.json")
        assertEquals(
            golden.readText().replace("\r\n", "\n"),
            run(stationary, fixedOnly).replace("\r\n", "\n"),
        )
    }

    @Test fun randomLossDependsOnSeed() {
        val lossy = lossyConfig(42)
        assertEquals(run(stationary, lossy), run(stationary, lossy))
        // Seeds 7 and 42 were checked once to draw different loss patterns at probability 0.5.
        val policies7 = replayJson.decodeFromString<ReplayReport>(run(stationary, lossyConfig(7))).policies
        val policies42 = replayJson.decodeFromString<ReplayReport>(run(stationary, lossy)).policies
        assertNotEquals(policies7, policies42)
    }

    private fun lossyConfig(seed: Long): File = File.createTempFile("lossy$seed", ".json").apply {
        deleteOnExit()
        writeText(
            """{"policies":[{"name":"fixed"},{"name":"adaptive"}],"seed":$seed,"gridMs":1000,
               "fixWindowMs":5000,"freshnessMs":120000,"maxResendAgeMs":120000,
               "randomLoss":{"enabled":true,"probability":0.5}}""",
        )
    }

    @Test fun nothingDeliveredReportsNullStatistics() {
        // Every send is lost, so every one of the 301 grid points is unknown.
        val allLost = File.createTempFile("allLost", ".json").apply {
            deleteOnExit()
            writeText("""{"policies":[{"name":"fixed"}],"randomLoss":{"enabled":true,"probability":1.0}}""")
        }
        val policy = replayJson.decodeFromString<ReplayReport>(run(stationary, allLost)).policies.single()
        assertEquals(0, policy.delivered)
        assertEquals(11, policy.lost)
        assertEquals(0, policy.knownPoints)
        assertEquals(301.0, policy.unknownSeconds, 0.0)
        assertEquals(301.0, policy.noUsableInformationSeconds, 0.0)
        assertEquals(null, policy.positionErrorM)
        assertEquals(null, policy.captureAgeS)
    }

    @Test fun adaptivePolicySendsLessThanFixedWhileStationary() {
        val report = replayJson.decodeFromString<ReplayReport>(run(stationary, defaultConfig))
        val fixed = report.policies.single { it.name == "fixed" }
        val adaptive = report.policies.single { it.name == "adaptive" }
        assertEquals(11, fixed.attempted)
        assertEquals(4, adaptive.attempted)
        assertTrue(adaptive.attempted < fixed.attempted)
    }

    @Test fun outageFailsSendsAndRetriesAtThirtySeconds() {
        val fixture = ReplayFixture(
            id = "outage",
            durationMs = 60_000,
            truth = listOf(TruthPoint(0, 10.0, 106.0), TruthPoint(60_000, 10.0, 106.0)),
            observations = (0..60).map { Observation(it * 1000L, 10.0, 106.0, 5.0, 0.0) },
            network = listOf(NetworkEvent(NetworkEventType.OUTAGE, 0, 10_000)),
        )
        val report = ReplayRunner.replay(fixture, ReplayConfig(policies = listOf(PolicyConfig("adaptive"))), "test")
        val policy = report.policies.single()
        assertEquals(1, policy.failedSends)
        assertEquals(2, policy.attempted)
        // Adaptive would wait 90 s after the failed send; the retry cap makes the resend land at 30 s.
        assertEquals(1, policy.delivered)
        assertEquals(30.0, policy.unknownSeconds, 0.0)
        // The delivered sample was captured at 0 s and delivered at 30 s, so it is 60 s old at the end.
        assertEquals(60.0, policy.captureAgeS!!.max, 0.0)
    }

    @Test fun freshnessBoundaryAndStaleResend() {
        // fixed sends every 30 s. t=0 is delivered; 30, 60, 90, 120, 150 fail (the sample captured at 30
        // is kept: at 150 its age is exactly 120 000 ms, only > maxResendAgeMs discards). At 180 its age is
        // 150 000 ms, so a new fix captured at 180 is taken and also fails (6 failed sends). 210, 240, 270
        // and 300 are delivered, so attempted = 11, failedSends = 6, delivered = 5. The sample held from
        // t = 0 is stale at t = 121..209 s (t = 120 is not stale, t = 210 has the new delivery): 89 s.
        val fixture = ReplayFixture(
            id = "freshness-boundary",
            durationMs = 300_000,
            truth = listOf(TruthPoint(0, 10.0, 106.0), TruthPoint(300_000, 10.0, 106.0)),
            observations = (0..300).map { Observation(it * 1000L, 10.0, 106.0, 5.0, 0.0) },
            network = listOf(NetworkEvent(NetworkEventType.OUTAGE, 10_000, 200_000)),
        )
        val report = ReplayRunner.replay(fixture, ReplayConfig(policies = listOf(PolicyConfig("fixed"))), "test")
        val policy = report.policies.single()
        assertEquals(11, policy.attempted)
        assertEquals(6, policy.failedSends)
        assertEquals(5, policy.delivered)
        assertEquals(89.0, policy.noUsableInformationSeconds, 0.0)
        // The four numbers above are the same whether or not the 150 s resend keeps its sample, because
        // the retry still fails. Capture age shows it: keeping it (captured 30) gives a median of 59 s;
        // discarding it (captured 150) gives 74 s.
        assertEquals(59.0, policy.captureAgeS!!.median, 0.0)
    }
}
