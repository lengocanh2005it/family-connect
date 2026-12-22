package com.familyconnect.app.core.location.replay

import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/** Seeded synthetic journeys shared by the tuning and simulation tests. */
internal object JourneyScenarios {
    private const val EARTH_RADIUS_M = 6371008.8
    private const val ORIGIN_LAT = 10.0
    private const val ORIGIN_LON = 106.0

    data class Leg(val durationMs: Long, val speedMps: Double, val headingDeg: Double)

    fun latLon(eastM: Double, northM: Double): Pair<Double, Double> =
        (ORIGIN_LAT + Math.toDegrees(northM / EARTH_RADIUS_M)) to
            (ORIGIN_LON + Math.toDegrees(eastM / (EARTH_RADIUS_M * cos(Math.toRadians(ORIGIN_LAT)))))

    private fun pointOnPath(legs: List<Leg>, tMs: Long): Triple<Double, Double, Double> {
        var east = 0.0
        var north = 0.0
        var t = 0L
        for (leg in legs) {
            if (tMs < t + leg.durationMs) {
                val distance = leg.speedMps * (tMs - t) / 1000.0
                val radians = Math.toRadians(leg.headingDeg)
                return Triple(east + sin(radians) * distance, north + cos(radians) * distance, leg.speedMps)
            }
            val distance = leg.speedMps * leg.durationMs / 1000.0
            val radians = Math.toRadians(leg.headingDeg)
            east += sin(radians) * distance
            north += cos(radians) * distance
            t += leg.durationMs
        }
        return Triple(east, north, legs.last().speedMps)
    }

    fun movingFixture(
        id: String,
        seed: Long,
        legs: List<Leg>,
        accuracyM: Double,
        sigmaM: Double,
        speedNoiseMps: Double,
        network: List<NetworkEvent>? = null,
        missingFromMs: Long? = null,
        missingToMs: Long? = null,
    ): ReplayFixture {
        val truth = mutableListOf<TruthPoint>()
        val (startLat, startLon) = latLon(0.0, 0.0)
        truth += TruthPoint(0, startLat, startLon)
        var east = 0.0
        var north = 0.0
        var t = 0L
        for (leg in legs) {
            val distance = leg.speedMps * leg.durationMs / 1000.0
            val radians = Math.toRadians(leg.headingDeg)
            east += sin(radians) * distance
            north += cos(radians) * distance
            t += leg.durationMs
            val (lat, lon) = latLon(east, north)
            truth += TruthPoint(t, lat, lon)
        }
        val random = Random(seed)
        val observations = mutableListOf<Observation>()
        for (ms in 0L..t step 1000L) {
            if (missingFromMs != null && missingToMs != null && ms in missingFromMs until missingToMs) continue
            val (trueEast, trueNorth, speed) = pointOnPath(legs, ms)
            val (lat, lon) = latLon(trueEast + random.nextGaussian() * sigmaM, trueNorth + random.nextGaussian() * sigmaM)
            val osSpeed = (speed + random.nextGaussian() * speedNoiseMps).coerceAtLeast(0.0)
            observations += Observation(ms, lat, lon, accuracyM, osSpeed)
        }
        return ReplayFixture(id = id, durationMs = t, truth = truth, observations = observations, network = network)
    }

    fun cityDriveLegs(seed: Long): List<Leg> {
        val random = Random(seed)
        val legs = mutableListOf<Leg>()
        var t = 0L
        var heading = 0.0
        var stopsDone = 0
        var nextStopAt = 120_000L
        while (t < 600_000L) {
            if (stopsDone < 2 && t == nextStopAt) {
                val duration = (30 + random.nextInt(31)) * 1000L
                legs += Leg(duration, 0.0, heading)
                t += duration
                stopsDone++
                nextStopAt = 360_000L
                continue
            }
            val turn = if (random.nextBoolean()) 90.0 else -90.0
            heading = (heading + turn + 360.0) % 360.0
            var duration = (20 + random.nextInt(21)) * 1000L
            val limit = if (stopsDone < 2) nextStopAt else 600_000L
            if (t + duration > limit) duration = limit - t
            legs += Leg(duration, 8.0 + random.nextDouble() * 4.0, heading)
            t += duration
        }
        return legs
    }
}
