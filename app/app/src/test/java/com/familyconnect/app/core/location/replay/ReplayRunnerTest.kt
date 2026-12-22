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

    @Test fun everyFixtureProducesAValidReport() {
        val fixtureFiles = fixtures.listFiles { file -> file.extension == "json" }.orEmpty().sorted()
        assertTrue(fixtureFiles.isNotEmpty())
        for (fixtureFile in fixtureFiles) {
            val fixture = replayJson.decodeFromString<ReplayFixture>(fixtureFile.readText())
            val report = replayJson.decodeFromString<ReplayReport>(run(fixtureFile, defaultConfig))
            assertEquals(fixtureFile.name, fixture.durationMs / 1000 + 1, report.policies.first().gridPoints.toLong())
            assertTrue(fixtureFile.name, report.policies.all { it.gridPoints.toLong() == fixture.durationMs / 1000 + 1 })
            for (policy in report.policies) {
                assertEquals(fixtureFile.name, policy.gridPoints.toDouble(), policy.knownPoints + policy.unknownSeconds, 0.0)
                assertTrue(fixtureFile.name, policy.attempted >= 0)
                assertTrue(fixtureFile.name, policy.fixFailures >= 0)
                assertTrue(fixtureFile.name, policy.failedSends >= 0)
                assertTrue(fixtureFile.name, policy.lost >= 0)
                assertTrue(fixtureFile.name, policy.delivered >= 0)
                assertTrue(fixtureFile.name, policy.knownPoints >= 0)
                assertTrue(fixtureFile.name, policy.unknownSeconds >= 0.0)
                assertTrue(fixtureFile.name, policy.noUsableInformationSeconds >= 0.0)
            }
            assertEquals(fixtureFile.name, run(fixtureFile, defaultConfig), run(fixtureFile, defaultConfig))
        }
    }

    @Test fun stationaryJitterMakesAdaptiveSendLess() {
        val report = replayJson.decodeFromString<ReplayReport>(run(fixtures.resolve("stationary-jitter.json"), defaultConfig))
        val fixed = report.policies.single { it.name == "fixed" }
        val adaptive = report.policies.single { it.name == "adaptive" }
        assertTrue(adaptive.attempted < fixed.attempted)
    }

    @Test fun steadyTravelMakesAdaptiveSendMore() {
        val report = replayJson.decodeFromString<ReplayReport>(run(fixtures.resolve("steady-travel.json"), defaultConfig))
        val fixed = report.policies.single { it.name == "fixed" }
        val adaptive = report.policies.single { it.name == "adaptive" }
        // 10 m/s at accuracy 5 with battery 80% selects the 15 s MOVING interval: sends at 0, 15, ..., 300.
        assertEquals(11, fixed.attempted)
        assertEquals(21, adaptive.attempted)
        assertTrue(adaptive.attempted > fixed.attempted)
    }

    @Test fun missingFixesProduceFixFailures() {
        val report = replayJson.decodeFromString<ReplayReport>(run(fixtures.resolve("missing-fixes.json"), defaultConfig))
        assertTrue(report.policies.single { it.name == "fixed" }.fixFailures > 0)
    }

    @Test fun outageDelayFixtureMatchesHandChecked() {
        // fixed sends at 0, 30, ..., 300 s: attempted 11.
        // Outage [60, 150): 60, 90, 120 fail. 150 succeeds but is in the delay window, delivering
        // at 170. 180 delivers at 200. 270 is in the loss window: lost 1. 210, 240, 300 deliver.
        // Delivered: 0, 30, 170, 200, 210, 240, 300 = 7 (11 = 7 + 3 + 1).
        // The 30 s sample stays visible from t = 30 until the 60 s capture arrives at 170; it is stale
        // from 151 to 169 (19 s). Its largest age is at t = 169: 169 - 30 = 139 s.
        val report = replayJson.decodeFromString<ReplayReport>(
            run(fixtures.resolve("outage-delay.json"), fixedOnly),
        )
        val policy = report.policies.single()
        assertEquals(11, policy.attempted)
        assertEquals(3, policy.failedSends)
        assertEquals(1, policy.lost)
        assertEquals(7, policy.delivered)
        assertEquals(0.0, policy.unknownSeconds, 0.0)
        assertEquals(19.0, policy.noUsableInformationSeconds, 0.0)
        assertEquals(139.0, policy.captureAgeS!!.max, 0.0)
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
