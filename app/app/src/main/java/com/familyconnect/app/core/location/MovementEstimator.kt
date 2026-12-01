package com.familyconnect.app.core.location

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

internal enum class MovementState { UNKNOWN, STATIONARY, MOVING }

/** One actual fix: monotonic time (e.g. `elapsedRealtime`), position and the OS accuracy (68% radius, metres). */
internal data class MovementFix(val elapsedMs: Long, val lat: Double, val lon: Double, val accuracyM: Double)

/**
 * The estimator's internal view. [speedMps] and [headingDeg] are filter estimates for decisions only:
 * they are never shown as GPS accuracy or sent as a sample. [reason] explains the last update.
 */
internal data class MovementEstimate(
    val state: MovementState,
    val speedMps: Double?,
    val headingDeg: Double?,
    val reason: String,
    val changed: Boolean = false,
)

/**
 * Initial tuning, frozen before the evaluation fixtures were run (#99). Later tuning uses separate fixtures.
 * - [processNoise]: white-acceleration spectral density (m²/s³); 0.3 lets a walker turn or stop within a
 *   few seconds while averaging out GPS wander.
 * - [enterMovingMps] / [exitMovingMps]: hysteresis around a slow walk (about 1.4 m/s); jitter rarely
 *   sustains 1 m/s, and the 0.5 m/s gap stops flapping.
 * - [movingEvidenceMs] / [stationaryEvidenceMs]: how long the evidence must hold; stopping is confirmed
 *   more slowly because a short pause (traffic light) should not count.
 * - [poorAccuracyM]: fixes worse than this never count as movement evidence (indoor / cell fixes).
 * - [resetGapMs]: longer than the 90 s stationary acquisition cadence (#101); after it the state is UNKNOWN.
 * - [gate]: χ² (2 degrees of freedom, 99.9%) for rejecting outliers; [maxRejections] in a row re-initialise.
 */
internal data class MovementConfig(
    val processNoise: Double = 0.05,
    val enterMovingMps: Double = 1.0,
    val exitMovingMps: Double = 0.8,
    val movingEvidenceMs: Long = 10_000,
    val stationaryEvidenceMs: Long = 30_000,
    val poorAccuracyM: Double = 50.0,
    val resetGapMs: Long = 150_000,
    val minFixes: Int = 3,
    val evidenceFixes: Int = 3,
    val gate: Double = 13.8,
    val maxRejections: Int = 3,
)

/**
 * A constant-velocity Kalman filter in a local east/north frame plus a movement state machine with
 * hysteresis. Kalman filtering is an established method; the team's contribution is this small
 * implementation, its parameters and their evaluation on the replay fixtures. Not thread-safe: one
 * instance per sharing session, created fresh for every new session.
 */
internal class MovementEstimator(private val config: MovementConfig = MovementConfig()) {
    private class Axis(var p: Double, var v: Double = 0.0, var pp: Double, var pv: Double = 0.0, var vv: Double = INITIAL_VELOCITY_VAR)

    private var frame: LocalFrame? = null
    private var east: Axis? = null
    private var north: Axis? = null
    private var lastMs = 0L
    private var accepted = 0
    private var rejections = 0
    private var state = MovementState.UNKNOWN
    private var evidenceFor: MovementState? = null
    private var evidenceSinceMs = 0L
    private var evidenceCount = 0

    fun reset() {
        frame = null
        east = null
        north = null
        accepted = 0
        rejections = 0
        state = MovementState.UNKNOWN
        evidenceFor = null
    }

    fun update(fix: MovementFix): MovementEstimate {
        if (!(fix.lat.isFinite() && fix.lon.isFinite() && fix.accuracyM.isFinite() && fix.accuracyM > 0)) {
            return estimate("ignored an invalid fix")
        }
        val e = east
        val n = north
        val f = frame
        if (e == null || n == null || f == null) return start(fix, "first fix")
        if (fix.elapsedMs <= lastMs) return estimate("ignored a fix that is not newer")
        val dt = (fix.elapsedMs - lastMs) / 1000.0
        if (fix.elapsedMs - lastMs > config.resetGapMs) return start(fix, "no fix for ${dt.toLong()} s")

        val r = (fix.accuracyM / ACCURACY_TO_SIGMA).let { it * it }
        predict(e, dt)
        predict(n, dt)
        val ye = f.east(fix.lon) - e.p
        val yn = f.north(fix.lat) - n.p
        if (ye * ye / (e.pp + r) + yn * yn / (n.pp + r) > config.gate) {
            lastMs = fix.elapsedMs
            return if (++rejections >= config.maxRejections) start(fix, "re-initialised after $rejections outliers")
            else estimate("rejected an outlier")
        }
        rejections = 0
        correct(e, ye, r)
        correct(n, yn, r)
        lastMs = fix.elapsedMs
        accepted++
        if (listOf(e.p, e.v, e.pp, e.vv, n.p, n.v, n.pp, n.vv).any { !it.isFinite() }) return start(fix, "filter reset")
        return classify(fix)
    }

    private fun classify(fix: MovementFix): MovementEstimate {
        val speed = speed()
        val evidence = when {
            accepted < config.minFixes || fix.accuracyM > config.poorAccuracyM -> null
            speed >= config.enterMovingMps -> MovementState.MOVING
            speed <= config.exitMovingMps -> MovementState.STATIONARY
            else -> evidenceFor // between the thresholds: the evidence run continues (hysteresis)
        }
        if (evidence != evidenceFor) {
            evidenceFor = evidence
            evidenceSinceMs = fix.elapsedMs
            evidenceCount = 0
        }
        evidenceCount++
        val needed = if (evidence == MovementState.MOVING) config.movingEvidenceMs else config.stationaryEvidenceMs
        if (evidence != null && evidence != state && evidenceCount >= config.evidenceFixes && fix.elapsedMs - evidenceSinceMs >= needed) {
            state = evidence
            return estimate("speed ${oneDecimal(speed)} m/s for ${(fix.elapsedMs - evidenceSinceMs) / 1000} s", changed = true)
        }
        return estimate(if (evidence == null) "no usable evidence" else "speed ${oneDecimal(speed)} m/s")
    }

    private fun start(fix: MovementFix, reason: String): MovementEstimate {
        val wasKnown = state != MovementState.UNKNOWN
        reset()
        val f = LocalFrame(fix.lat, fix.lon)
        val r = (fix.accuracyM / ACCURACY_TO_SIGMA).let { it * it }
        frame = f
        east = Axis(p = 0.0, pp = r)
        north = Axis(p = 0.0, pp = r)
        lastMs = fix.elapsedMs
        accepted = 1
        return estimate(reason, changed = wasKnown)
    }

    private fun predict(a: Axis, dt: Double) {
        val q = config.processNoise
        a.p += a.v * dt
        a.pp += 2 * dt * a.pv + dt * dt * a.vv + q * dt * dt * dt / 3
        a.pv += dt * a.vv + q * dt * dt / 2
        a.vv += q * dt
    }

    private fun correct(a: Axis, y: Double, r: Double) {
        val s = a.pp + r
        val kp = a.pp / s
        val kv = a.pv / s
        a.p += kp * y
        a.v += kv * y
        a.vv -= kv * a.pv
        a.pv *= 1 - kp
        a.pp *= 1 - kp
    }

    private fun oneDecimal(value: Double) = String.format(Locale.ROOT, "%.1f", value)

    private fun speed() = hypot(east?.v ?: 0.0, north?.v ?: 0.0)

    private fun estimate(reason: String, changed: Boolean = false): MovementEstimate {
        val known = east != null && accepted >= config.minFixes
        val heading = if (known) (atan2(east!!.v, north!!.v) * 180 / PI + 360) % 360 else null
        return MovementEstimate(state, speed().takeIf { known }, heading, reason, changed)
    }

    private companion object {
        /** Android accuracy is a 68% horizontal radius; for a circular Gaussian that is about 1.5 σ per axis. */
        const val ACCURACY_TO_SIGMA = 1.5
        /** Velocity is unknown at the first fix: up to town driving speed, (15 m/s)² per axis. */
        const val INITIAL_VELOCITY_VAR = 225.0
    }
}
