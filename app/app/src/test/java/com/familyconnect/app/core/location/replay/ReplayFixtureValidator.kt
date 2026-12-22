package com.familyconnect.app.core.location.replay

import java.io.File
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

// allowSpecialFloatingPointValues lets NaN/Infinity tokens parse so the validator can reject them.
@OptIn(ExperimentalSerializationApi::class)
internal val replayJson = Json {
    ignoreUnknownKeys = true
    allowSpecialFloatingPointValues = true
}

internal object ReplayFixtureValidator {
    fun load(file: File): ReplayFixture {
        val fixture = try {
            replayJson.decodeFromString<ReplayFixture>(file.readText())
        } catch (e: IllegalArgumentException) {
            throw ReplayInputException("${file.name}: cannot parse JSON: ${e.message}")
        }
        validate(fixture, file.name)
        return fixture
    }

    fun validateConfig(config: ReplayConfig, name: String = "config") {
        fun reject(path: String, reason: String): Nothing = throw ReplayInputException("$name: $path: $reason")
        if (config.gridMs <= 0) reject("gridMs", "must be > 0")
        if (config.fixWindowMs < 0) reject("fixWindowMs", "must be >= 0")
        if (config.freshnessMs < 0) reject("freshnessMs", "must be >= 0")
        if (config.maxResendAgeMs < 0) reject("maxResendAgeMs", "must be >= 0")
        if (!(config.randomLoss.probability in 0.0..1.0)) reject("randomLoss.probability", "must be within [0, 1]")
        config.policies.forEachIndexed { i, policy ->
            if (policy.name != "fixed" && policy.name != "adaptive" && policy.name != "event") {
                reject("policies[$i].name", "unknown policy \"${policy.name}\"")
            }
        }
    }

    fun validate(fixture: ReplayFixture, fileName: String) {
        fun reject(path: String, reason: String): Nothing = throw ReplayInputException("$fileName: $path: $reason")

        fun coordinate(value: Double, path: String, limit: Double) {
            if (!value.isFinite()) reject(path, "must be a finite number")
            if (value < -limit || value > limit) reject(path, "must be within [-$limit, $limit]")
        }

        fun nonNegative(value: Double, path: String) {
            if (!value.isFinite()) reject(path, "must be a finite number")
            if (value < 0) reject(path, "must be >= 0")
        }

        fun strictlyIncreasing(path: String, times: List<Long>) {
            for (i in 1 until times.size) {
                if (times[i] <= times[i - 1]) reject("$path[$i].tMs", "must be strictly increasing")
            }
        }

        fixture.truth.forEachIndexed { i, point ->
            coordinate(point.lat, "truth[$i].lat", 90.0)
            coordinate(point.lon, "truth[$i].lon", 180.0)
        }
        fixture.observations.forEachIndexed { i, observation ->
            coordinate(observation.lat, "observations[$i].lat", 90.0)
            coordinate(observation.lon, "observations[$i].lon", 180.0)
            nonNegative(observation.accuracyM, "observations[$i].accuracyM")
            observation.speedMps?.let { nonNegative(it, "observations[$i].speedMps") }
        }
        fixture.battery?.forEachIndexed { i, entry ->
            if (entry.pct !in 0..100) reject("battery[$i].pct", "must be within 0..100")
        }
        fixture.network?.forEachIndexed { i, event ->
            if (event.toMs <= event.fromMs) reject("network[$i].toMs", "must be greater than fromMs")
            if (event.delayMs < 0) reject("network[$i].delayMs", "must be >= 0")
        }
        strictlyIncreasing("truth", fixture.truth.map { it.tMs })
        strictlyIncreasing("observations", fixture.observations.map { it.tMs })
        strictlyIncreasing("battery", fixture.battery.orEmpty().map { it.tMs })
    }
}
