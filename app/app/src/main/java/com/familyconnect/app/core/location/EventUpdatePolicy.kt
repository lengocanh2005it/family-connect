package com.familyconnect.app.core.location

import kotlin.math.abs
import kotlinx.serialization.Serializable

@Serializable
internal data class EventUpdateConfig(
    val minSpacingMs: Long = 10_000,
    val movedSpacingMs: Long = 15_000,
    val failureSpacingMs: Long = 15_000,
    val timingToleranceMs: Long = 1_000,
    val maxWaitMs: Long = 90_000,
    val retryMaxAgeMs: Long = 30_000,
    val firstFixAccuracyM: Double = 100.0,
    val eventAccuracyM: Double = 50.0,
    val movedM: Double = 50.0,
    val turnDeg: Double = 45.0,
    val lowBatteryPct: Int = 15,
)

internal enum class EventAction { HOLD, SEND, RETRY }

internal enum class EventReason {
    INVALID_FIX, MIN_SPACING, RETRY, FIRST_FIX, MAX_WAIT, LOW_BATTERY, POOR_ACCURACY, OUTLIER,
    STARTED_MOVING, STOPPED_MOVING, TURNED, MOVED, NO_CHANGE,
}

internal data class EventDecision(val action: EventAction, val reason: EventReason)

internal class EventUpdatePolicy(val config: EventUpdateConfig = EventUpdateConfig()) {
    private data class Sample(
        val latitude: Double,
        val longitude: Double,
        val accuracyM: Double,
        val state: MovementState,
        val courseDeg: Double?,
    )

    private data class Attempt(
        val latitude: Double,
        val longitude: Double,
        val state: MovementState,
        val courseDeg: Double?,
    )

    private var lastAcknowledged: Sample? = null
    private var previousCourseDeg: Double? = null
    private var remembered: Attempt? = null
    private var lastAttemptMs: Long? = null
    private var attemptInFlight = false
    private var lastAttemptFailed = false

    fun decide(
        observation: MovementObservation,
        reading: MovementReading,
        sinceStartMs: Long,
        sinceAckMs: Long?,
        pendingAgeMs: Long?,
        batteryPct: Int?,
    ): EventDecision {
        val decision = evaluate(observation, reading, sinceStartMs, sinceAckMs, pendingAgeMs, batteryPct)
        if (reading.lastObservationMs == observation.elapsedMs) {
            previousCourseDeg = reading.courseDeg
            adoptKnownStateAndCourse(reading)
        }
        return decision
    }

    fun attemptStarted(observation: MovementObservation, reading: MovementReading, retry: Boolean) {
        if (!retry) {
            remembered = Attempt(observation.latitude, observation.longitude, reading.state, reading.courseDeg)
        }
        lastAttemptMs = observation.elapsedMs
        attemptInFlight = true
        lastAttemptFailed = false
    }

    fun acknowledged(latitude: Double, longitude: Double, accuracyM: Double) {
        val sample = remembered
        val matched = if (attemptInFlight && sample != null && sample.latitude == latitude && sample.longitude == longitude) sample else null
        lastAcknowledged = Sample(
            latitude, longitude, accuracyM,
            matched?.state ?: MovementState.UNKNOWN,
            matched?.courseDeg,
        )
        if (attemptInFlight) {
            attemptInFlight = false
            remembered = null
        } else {
            lastAttemptMs = null
        }
        lastAttemptFailed = false
    }

    fun failed() {
        attemptInFlight = false
        lastAttemptFailed = true
    }

    fun reset() {
        lastAcknowledged = null
        previousCourseDeg = null
        remembered = null
        lastAttemptMs = null
        attemptInFlight = false
        lastAttemptFailed = false
    }

    private fun evaluate(
        observation: MovementObservation,
        reading: MovementReading,
        sinceStartMs: Long,
        sinceAckMs: Long?,
        pendingAgeMs: Long?,
        batteryPct: Int?,
    ): EventDecision {
        val accuracyM = observation.accuracyM?.toDouble()
        if (accuracyM == null || !accuracyM.isFinite() || accuracyM < 0.0 ||
            !observation.latitude.isFinite() || observation.latitude !in -90.0..90.0 ||
            !observation.longitude.isFinite() || observation.longitude !in -180.0..180.0
        ) return hold(EventReason.INVALID_FIX)

        val spacingMs = lastAttemptMs?.let { observation.elapsedMs - it } ?: sinceAckMs
        val spacingLimitMs = if (lastAttemptFailed) config.failureSpacingMs else config.minSpacingMs
        if (spacingMs != null && spacingMs < spacingLimitMs - config.timingToleranceMs) return hold(EventReason.MIN_SPACING)

        if (pendingAgeMs != null && pendingAgeMs < config.retryMaxAgeMs) {
            return EventDecision(EventAction.RETRY, EventReason.RETRY)
        }

        val ack = lastAcknowledged
        if (ack == null && accuracyM <= config.firstFixAccuracyM) {
            return EventDecision(EventAction.SEND, EventReason.FIRST_FIX)
        }
        if ((sinceAckMs ?: sinceStartMs) >= config.maxWaitMs - config.timingToleranceMs) {
            return EventDecision(EventAction.SEND, EventReason.MAX_WAIT)
        }
        if (batteryPct != null && batteryPct in 0 until config.lowBatteryPct) return hold(EventReason.LOW_BATTERY)
        if (accuracyM > config.eventAccuracyM) return hold(EventReason.POOR_ACCURACY)
        if (reading.lastObservationMs != observation.elapsedMs) return hold(EventReason.OUTLIER)
        if (ack == null) return hold(EventReason.NO_CHANGE)

        when {
            ack.state == MovementState.STATIONARY && reading.state == MovementState.MOVING ->
                return EventDecision(EventAction.SEND, EventReason.STARTED_MOVING)
            ack.state == MovementState.MOVING && reading.state == MovementState.STATIONARY ->
                return EventDecision(EventAction.SEND, EventReason.STOPPED_MOVING)
        }

        val course = reading.courseDeg
        val previousCourse = previousCourseDeg
        val ackCourse = ack.courseDeg
        if (course != null && previousCourse != null && ackCourse != null &&
            angleBetween(course, ackCourse) > config.turnDeg &&
            angleBetween(previousCourse, ackCourse) > config.turnDeg
        ) return EventDecision(EventAction.SEND, EventReason.TURNED)

        val distanceM = straightLineMeters(ack.latitude, ack.longitude, observation.latitude, observation.longitude)
        if (distanceM > config.movedM && distanceM > ack.accuracyM + accuracyM) {
            return if (spacingMs == null || spacingMs >= config.movedSpacingMs - config.timingToleranceMs) {
                EventDecision(EventAction.SEND, EventReason.MOVED)
            } else {
                hold(EventReason.MIN_SPACING)
            }
        }
        return hold(EventReason.NO_CHANGE)
    }

    private fun adoptKnownStateAndCourse(reading: MovementReading) {
        val ack = lastAcknowledged ?: return
        val state = if (ack.state == MovementState.UNKNOWN && reading.state != MovementState.UNKNOWN) reading.state else ack.state
        val course = if (ack.courseDeg == null && reading.courseDeg != null) reading.courseDeg else ack.courseDeg
        if (state != ack.state || course != ack.courseDeg) lastAcknowledged = ack.copy(state = state, courseDeg = course)
    }

    private fun angleBetween(a: Double, b: Double): Double {
        val diff = abs(a - b) % 360.0
        return minOf(diff, 360.0 - diff)
    }

    private fun hold(reason: EventReason) = EventDecision(EventAction.HOLD, reason)
}
