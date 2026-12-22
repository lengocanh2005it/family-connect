package com.familyconnect.app.core.location

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

internal data class MovementObservation(
    val elapsedMs: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float?,
    val speedMps: Float?,
)

internal enum class MovementState { STATIONARY, MOVING, UNKNOWN }

internal enum class MovementReason { NOT_ENOUGH_EVIDENCE, SPEED_ABOVE_ENTER, SPEED_BELOW_EXIT, GAP, OUTLIERS }

internal data class MovementReading(
    val state: MovementState,
    val reason: MovementReason,
    val lastObservationMs: Long?,
    val courseDeg: Double? = null,
)

/** Constant-velocity Kalman estimator and movement state machine for F29 (issue #99); estimates stay private. */
internal class MovementEstimator(
    private val gapLimitMs: () -> Long = { GAP_MS },
    private val nowMs: () -> Long,
) {
    private var state = MovementState.UNKNOWN
    private var reason = MovementReason.NOT_ENOUGH_EVIDENCE
    private var lastSeenMs: Long? = null; private var lastAcceptedMs: Long? = null
    private var rejected = 0
    private var lastValidSpeedMps = 0.0
    private var movingSinceMs: Long? = null; private var stationarySinceMs: Long? = null
    private var initialised = false
    private var originLat = 0.0; private var originLon = 0.0
    private var x = 0.0; private var y = 0.0; private var vx = 0.0; private var vy = 0.0
    private var p00 = 0.0; private var p01 = 0.0; private var p11 = 0.0
    private var filterMs = 0L

    fun reading(): MovementReading {
        val accepted = lastAcceptedMs
        if (accepted != null && nowMs() - accepted > gapLimitMs()) {
            resetTracking()
            reason = MovementReason.GAP
        }
        return snapshot()
    }

    fun reset() {
        resetTracking()
        lastSeenMs = null
    }

    fun observe(observation: MovementObservation): MovementReading {
        val seen = lastSeenMs
        if (seen != null && observation.elapsedMs <= seen) return snapshot()
        lastSeenMs = observation.elapsedMs
        val accepted = lastAcceptedMs
        if (accepted != null && observation.elapsedMs - accepted > gapLimitMs()) {
            resetTracking()
            reason = MovementReason.GAP
        }
        if (!isValid(observation)) return snapshot()
        val osSpeed = observation.speedMps?.takeIf { it.isFinite() && it >= 0f }?.toDouble()
        if (!initialised) {
            initialise(observation, osSpeed)
            return snapshot()
        }
        val dt = (observation.elapsedMs - filterMs) / 1000.0
        if (!propagate(observation.elapsedMs)) {
            resetTracking()
            return snapshot()
        }

        val ix = metresEast(observation.longitude) - x
        val iy = metresNorth(observation.latitude) - y
        val sigma = max(observation.accuracyM!!.toDouble(), MIN_MEASUREMENT_SIGMA_M)
        val s = p00 + sigma * sigma
        val currentSpeed = osSpeed ?: 0.0
        val reach = maxOf(currentSpeed, lastValidSpeedMps) * dt
        lastValidSpeedMps = currentSpeed
        if (hypot(ix, iy) > sqrt(GATE_CHI_SQUARE * s) + reach) {
            rejected++
            if (rejected >= MAX_CONSECUTIVE_REJECTIONS) {
                initialise(observation, osSpeed)
                state = MovementState.UNKNOWN
                reason = MovementReason.OUTLIERS
            }
            return snapshot()
        }
        rejected = 0
        val k0 = p00 / s
        val k1 = p01 / s
        x += k0 * ix; y += k0 * iy
        vx += k1 * ix; vy += k1 * iy
        val priorP01 = p01
        p00 -= k0 * p00
        p01 -= k0 * p01
        p11 -= k1 * priorP01
        if (!isValidFilter()) {
            resetTracking()
            return snapshot()
        }
        lastAcceptedMs = observation.elapsedMs
        updateState(observation.elapsedMs, hypot(vx, vy), osSpeed)
        return snapshot()
    }

    private fun initialise(observation: MovementObservation, osSpeed: Double?) {
        initialised = true
        lastValidSpeedMps = osSpeed ?: 0.0
        originLat = observation.latitude; originLon = observation.longitude
        x = 0.0; y = 0.0; vx = 0.0; vy = 0.0
        val sigma = max(observation.accuracyM!!.toDouble(), MIN_MEASUREMENT_SIGMA_M)
        p00 = sigma * sigma; p01 = 0.0; p11 = INITIAL_VELOCITY_SIGMA_MPS * INITIAL_VELOCITY_SIGMA_MPS
        filterMs = observation.elapsedMs; lastAcceptedMs = observation.elapsedMs
        rejected = 0; movingSinceMs = null; stationarySinceMs = null
    }

    private fun propagate(elapsedMs: Long): Boolean {
        val dt = (elapsedMs - filterMs) / 1000.0
        x += vx * dt; y += vy * dt
        val dt2 = dt * dt
        val qa = PROCESS_NOISE * PROCESS_NOISE
        val n00 = p00 + 2 * dt * p01 + dt2 * p11 + qa * dt2 * dt2 / 4.0
        val n01 = p01 + dt * p11 + qa * dt2 * dt / 2.0
        p00 = n00; p01 = n01; p11 += qa * dt2
        filterMs = elapsedMs
        return isValidFilter()
    }

    private fun updateState(elapsedMs: Long, speed: Double, osSpeed: Double?) {
        val moving = osSpeed != null && osSpeed > OS_SPEED_VETO_MPS && speed >= ENTER_MOVING_MPS
        val stationary = if (osSpeed != null) osSpeed <= OS_SPEED_VETO_MPS else speed <= ENTER_STATIONARY_MPS
        when {
            moving -> {
                stationarySinceMs = null
                val since = movingSinceMs ?: elapsedMs
                movingSinceMs = since
                if (state != MovementState.MOVING && elapsedMs - since >= MOVING_EVIDENCE_MS) {
                    state = MovementState.MOVING; reason = MovementReason.SPEED_ABOVE_ENTER
                }
            }
            stationary -> {
                movingSinceMs = null
                val since = stationarySinceMs ?: elapsedMs
                stationarySinceMs = since
                if (state != MovementState.STATIONARY && elapsedMs - since >= STATIONARY_EVIDENCE_MS) {
                    state = MovementState.STATIONARY; reason = MovementReason.SPEED_BELOW_EXIT
                }
            }
            else -> { movingSinceMs = null; stationarySinceMs = null }
        }
    }

    private fun metresEast(lon: Double): Double {
        var delta = lon - originLon
        while (delta > 180.0) delta -= 360.0
        while (delta < -180.0) delta += 360.0
        return delta * PI / 180.0 * EARTH_RADIUS_M * cos(originLat * PI / 180.0)
    }

    private fun metresNorth(lat: Double) = (lat - originLat) * PI / 180.0 * EARTH_RADIUS_M

    private fun isValid(observation: MovementObservation): Boolean {
        val accuracy = observation.accuracyM ?: return false
        return observation.latitude.isFinite() && observation.latitude in -90.0..90.0 &&
            observation.longitude.isFinite() && observation.longitude in -180.0..180.0 &&
            accuracy.isFinite() && accuracy >= 0f && accuracy <= MAX_ACCURACY_M
    }

    private fun isValidFilter(): Boolean =
        x.isFinite() && y.isFinite() && vx.isFinite() && vy.isFinite() &&
            p00.isFinite() && p01.isFinite() && p11.isFinite() && p00 >= 0.0 && p11 >= 0.0

    private fun resetTracking() {
        state = MovementState.UNKNOWN; reason = MovementReason.NOT_ENOUGH_EVIDENCE
        lastAcceptedMs = null; rejected = 0; lastValidSpeedMps = 0.0; movingSinceMs = null; stationarySinceMs = null
        initialised = false; originLat = 0.0; originLon = 0.0
        x = 0.0; y = 0.0; vx = 0.0; vy = 0.0
        p00 = 0.0; p01 = 0.0; p11 = 0.0; filterMs = 0L
    }

    private fun snapshot() = MovementReading(state, reason, lastAcceptedMs, courseDeg())

    private fun courseDeg(): Double? {
        if (state != MovementState.MOVING || hypot(vx, vy) < MIN_COURSE_SPEED_MPS) return null
        val degrees = Math.toDegrees(atan2(vx, vy))
        return ((degrees % 360.0) + 360.0) % 360.0
    }

    private companion object {
        const val EARTH_RADIUS_M = 6371008.8
        const val PROCESS_NOISE = 0.5
        const val INITIAL_VELOCITY_SIGMA_MPS = 5.0
        const val MIN_MEASUREMENT_SIGMA_M = 3.0
        const val MAX_ACCURACY_M = 100f
        const val GAP_MS = 30_000L
        const val GATE_CHI_SQUARE = 9.21
        const val MAX_CONSECUTIVE_REJECTIONS = 3
        const val ENTER_MOVING_MPS = 1.0
        const val ENTER_STATIONARY_MPS = 0.5
        const val OS_SPEED_VETO_MPS = 0.5
        const val MOVING_EVIDENCE_MS = 10_000L
        const val STATIONARY_EVIDENCE_MS = 20_000L
        const val MIN_COURSE_SPEED_MPS = 2.0
    }
}
