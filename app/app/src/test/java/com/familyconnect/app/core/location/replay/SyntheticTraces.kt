package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.LocalFrame
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Seeded synthetic journeys, one row per second, around a made-up origin in the open sea (0.5, 0.5).
 * Observation error is a Gauss–Markov process (correlated "wander", like real GPS jitter) with
 * standard deviation [Spec.noiseM] per axis; reported accuracy is about 1.5 × that (a 68% radius).
 * `java.util.Random` is specified to give the same sequence for a seed on every JVM.
 */
internal object SyntheticTraces {
    const val ORIGIN_LAT = 0.5
    const val ORIGIN_LON = 0.5
    private const val NOISE_TAU_S = 20.0

    /** Constant [speedMps] towards [headingDeg] (0 = north, 90 = east) for [seconds]. */
    data class Leg(val seconds: Int, val speedMps: Double, val headingDeg: Double = 90.0)

    data class Spec(
        val name: String,
        val legs: List<Leg>,
        val seed: Long = 29,
        val noiseM: Double = 5.0,
        val missingS: List<IntRange> = emptyList(),
        /** Second → extra error in metres (an outlier fix with a poorer reported accuracy). */
        val outliers: Map<Int, Double> = emptyMap(),
        val network: List<NetworkEvent> = emptyList(),
    )

    val stationary = Spec("stationary-jitter", listOf(Leg(600, 0.0)), outliers = mapOf(300 to 80.0))
    val walkingTurn = Spec("walk-turn", listOf(Leg(300, 1.4, 90.0), Leg(300, 1.4, 0.0)), noiseM = 4.0)
    val stopAndGo = Spec("stop-and-go", listOf(Leg(180, 0.0), Leg(240, 1.4, 90.0), Leg(180, 0.0), Leg(300, 1.4, 180.0)))
    val driving = Spec("drive", listOf(Leg(300, 12.0, 45.0), Leg(60, 0.0), Leg(240, 12.0, 135.0)), noiseM = 4.0)
    val gapsAndOutage = Spec(
        "walk-gaps-outage",
        listOf(Leg(720, 1.4, 90.0)),
        missingS = listOf(200 until 260),
        network = listOf(NetworkEvent.Outage(400_000, 520_000), NetworkEvent.Delay(600_000, 700_000, 8_000)),
    )

    val all = listOf(stationary, walkingTurn, stopAndGo, driving, gapsAndOutage)

    fun generate(spec: Spec): Trace {
        val random = Random(spec.seed)
        val frame = LocalFrame(ORIGIN_LAT, ORIGIN_LON)
        val a = exp(-1 / NOISE_TAU_S)
        val step = spec.noiseM * sqrt(1 - a * a)
        var east = 0.0
        var north = 0.0
        var noiseE = random.nextGaussian() * spec.noiseM
        var noiseN = random.nextGaussian() * spec.noiseM
        val points = mutableListOf<TracePoint>()
        var t = 0
        spec.legs.forEach { leg ->
            repeat(leg.seconds) {
                noiseE = a * noiseE + step * random.nextGaussian()
                noiseN = a * noiseN + step * random.nextGaussian()
                val outlier = spec.outliers[t] ?: 0.0
                val accuracy = spec.noiseM * 1.5 * (0.8 + 0.4 * random.nextDouble()) + outlier / 4
                val speed = max(0.0, leg.speedMps + 0.3 * random.nextGaussian())
                val obs = Observation(lat(north + noiseN + outlier), lon(frame, east + noiseE), round(accuracy), round(speed))
                points += TracePoint(t * 1000L, lat(north), lon(frame, east), obs.takeIf { spec.missingS.none { t in it } })
                val rad = leg.headingDeg * PI / 180
                east += leg.speedMps * sin(rad)
                north += leg.speedMps * cos(rad)
                t++
            }
        }
        return Trace("${spec.name}@seed${spec.seed}", points, spec.network)
    }

    private fun lat(north: Double) = ORIGIN_LAT + north / LocalFrame.METRES_PER_DEG
    private fun lon(frame: LocalFrame, east: Double) = ORIGIN_LON + east / (frame.east(ORIGIN_LON + 1.0))
    private fun round(value: Double) = Math.round(value * 10) / 10.0
}
