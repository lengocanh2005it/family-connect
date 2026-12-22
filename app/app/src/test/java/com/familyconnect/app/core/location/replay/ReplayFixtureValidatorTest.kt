package com.familyconnect.app.core.location.replay

import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayFixtureValidatorTest {
    private val valid = """
        {"schemaVersion":1,"id":"t","durationMs":2000,
         "truth":[{"tMs":0,"lat":10.0,"lon":106.0},{"tMs":2000,"lat":10.0,"lon":106.0}],
         "observations":[{"tMs":0,"lat":10.0,"lon":106.0,"accuracyM":5,"speedMps":0}],
         "battery":[{"tMs":0,"pct":80}],
         "network":[{"type":"delay","fromMs":0,"toMs":1000,"delayMs":100}]}
    """.trimIndent()

    private fun rejects(json: String, vararg expected: String) {
        val file = File.createTempFile("fixture", ".json").apply { deleteOnExit(); writeText(json) }
        val error = assertThrows(ReplayInputException::class.java) { ReplayFixtureValidator.load(file) }
        val message = error.message.orEmpty()
        assertTrue("expected file name in: $message", file.name in message)
        expected.forEach { assertTrue("expected \"$it\" in: $message", it in message) }
    }

    @Test fun acceptsValidFixture() {
        val file = File.createTempFile("fixture", ".json").apply { deleteOnExit(); writeText(valid) }
        ReplayFixtureValidator.load(file)
    }

    @Test fun rejectsLatitudeOutOfRange() = rejects(valid.replace("\"lat\":10.0", "\"lat\":91.0"), "truth[0].lat", "[-90.0, 90.0]")

    @Test fun rejectsLongitudeOutOfRange() = rejects(valid.replace("\"lon\":106.0", "\"lon\":181.0"), "truth[0].lon", "[-180.0, 180.0]")

    @Test fun rejectsNanCoordinate() = rejects(valid.replace("\"lat\":10.0", "\"lat\":NaN"), "truth[0].lat", "finite")

    @Test fun rejectsNegativeAccuracy() = rejects(valid.replace("\"accuracyM\":5", "\"accuracyM\":-1"), "observations[0].accuracyM", ">= 0")

    @Test fun rejectsNegativeSpeed() = rejects(valid.replace("\"speedMps\":0", "\"speedMps\":-1"), "observations[0].speedMps", ">= 0")

    private fun rejectsConfig(config: ReplayConfig, vararg expected: String) {
        val error = assertThrows(ReplayInputException::class.java) {
            ReplayRunner.replay(ReplayFixtureValidator.load(File.createTempFile("fixture", ".json").apply { deleteOnExit(); writeText(valid) }), config, "test")
        }
        val message = error.message.orEmpty()
        expected.forEach { assertTrue("expected \"$it\" in: $message", it in message) }
    }

    @Test fun rejectsZeroGridInterval() = rejectsConfig(ReplayConfig(gridMs = 0), "gridMs", "> 0")

    @Test fun rejectsNegativeGridInterval() = rejectsConfig(ReplayConfig(gridMs = -1000), "gridMs", "> 0")

    @Test fun rejectsNegativeWindowsAndAges() {
        rejectsConfig(ReplayConfig(fixWindowMs = -1), "fixWindowMs", ">= 0")
        rejectsConfig(ReplayConfig(freshnessMs = -1), "freshnessMs", ">= 0")
        rejectsConfig(ReplayConfig(maxResendAgeMs = -1), "maxResendAgeMs", ">= 0")
    }

    @Test fun rejectsLossProbabilityOutsideUnitRange() =
        rejectsConfig(ReplayConfig(randomLoss = RandomLossConfig(true, 1.5)), "randomLoss.probability", "[0, 1]")

    @Test fun rejectsUnknownPolicyName() =
        rejectsConfig(ReplayConfig(policies = listOf(PolicyConfig("magic"))), "policies[0].name", "magic")

    @Test fun rejectsBatteryAboveOneHundred() = rejects(valid.replace("\"pct\":80", "\"pct\":101"), "battery[0].pct", "0..100")

    @Test fun rejectsNonIncreasingTruthTimes() =
        rejects(valid.replace("\"tMs\":2000,\"lat\":10.0,\"lon\":106.0}]", "\"tMs\":0,\"lat\":10.0,\"lon\":106.0}]"), "truth[1].tMs", "strictly increasing")

    @Test fun rejectsNonIncreasingObservationTimes() {
        val json = valid.replace(
            "\"observations\":[{\"tMs\":0,\"lat\":10.0,\"lon\":106.0,\"accuracyM\":5,\"speedMps\":0}]",
            "\"observations\":[{\"tMs\":0,\"lat\":10.0,\"lon\":106.0,\"accuracyM\":5,\"speedMps\":0}," +
                "{\"tMs\":0,\"lat\":10.0,\"lon\":106.0,\"accuracyM\":5,\"speedMps\":0}]",
        )
        rejects(json, "observations[1].tMs", "strictly increasing")
    }

    @Test fun rejectsNonIncreasingBatteryTimes() {
        val json = valid.replace("\"battery\":[{\"tMs\":0,\"pct\":80}]", "\"battery\":[{\"tMs\":0,\"pct\":80},{\"tMs\":0,\"pct\":90}]")
        rejects(json, "battery[1].tMs", "strictly increasing")
    }

    @Test fun rejectsEmptyNetworkWindow() =
        rejects(valid.replace("\"toMs\":1000", "\"toMs\":0"), "network[0].toMs", "greater than fromMs")

    @Test fun rejectsNegativeDelay() = rejects(valid.replace("\"delayMs\":100", "\"delayMs\":-1"), "network[0].delayMs", ">= 0")
}
