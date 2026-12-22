package com.familyconnect.app.core.location

import kotlinx.serialization.Serializable

@Serializable
internal data class AcquisitionConfig(
    val checkingMs: Long = 5_000,
    val checkLimitMs: Long = 60_000,
    val checkEvidenceMs: Long = 20_000,
    val movingMs: Long = 15_000,
    val defaultMs: Long = 30_000,
    val settleMs: Long = 120_000,
    val pauseMs: Long = 90_000,
    val probeTimeoutMs: Long = 15_000,
    val gapMarginMs: Long = 20_000,
    val minGapMs: Long = 30_000,
    val speedHintMps: Double = 0.5,
    val movedM: Double = 50.0,
    val lowBatteryPct: Int = 15,
)

internal enum class AcquisitionMode { CHECKING, MOVING, SETTLING, DEFAULT, PAUSED, PROBING }

internal enum class AcquisitionReason {
    STARTED, STATE_LOST, POSSIBLE_START, POSSIBLE_STOP, PROBE_MISSED, UNSETTLED, SEND_PENDING,
    MOVING, STATIONARY, PROBE_DUE, LOW_BATTERY,
}

/** [intervalMs] is the requested time between observations; null means no location is requested. */
internal data class AcquisitionPlan(
    val mode: AcquisitionMode,
    val reason: AcquisitionReason,
    val intervalMs: Long?,
    val nextProbeAtMs: Long? = null,
)

/** Decides how often to ask for an observation (issue #101); all times are one monotonic clock. */
internal class AcquisitionPlanner(val config: AcquisitionConfig = AcquisitionConfig()) {
    var plan: AcquisitionPlan? = null
        private set

    private var enteredMs = 0L
    private var stateAtEntry: MovementState? = null
    private var firstAcceptedMs: Long? = null
    private var lastAcceptedMs: Long? = null
    private var previous: MovementObservation? = null
    private var hint = false
    private var stillSinceMs: Long? = null

    fun start(nowMs: Long, batteryPct: Int?): AcquisitionPlan {
        reset()
        enteredMs = nowMs
        val mode = if (isLow(batteryPct)) AcquisitionMode.PROBING else AcquisitionMode.CHECKING
        return planFor(mode, AcquisitionReason.STARTED).also { plan = it }
    }

    fun observed(observation: MovementObservation, reading: MovementReading) {
        if (reading.lastObservationMs != observation.elapsedMs) return
        val speed = observation.speedMps?.takeIf { it.isFinite() && it >= 0f }
        hint = when (reading.state) {
            MovementState.STATIONARY -> (speed != null && speed > config.speedHintMps) || movedAway(observation)
            MovementState.MOVING -> speed != null && speed <= config.speedHintMps
            MovementState.UNKNOWN -> false
        }
        previous = observation
        if (firstAcceptedMs == null) firstAcceptedMs = observation.elapsedMs
        lastAcceptedMs = observation.elapsedMs
    }

    fun update(
        nowMs: Long,
        state: MovementState,
        confirmedSendAtMs: Long?,
        sendPending: Boolean,
        batteryPct: Int?,
    ): AcquisitionPlan {
        val current = plan ?: start(nowMs, batteryPct)
        if (stateAtEntry == null) stateAtEntry = state
        if (state != MovementState.STATIONARY || hint) stillSinceMs = null
        else if (stillSinceMs == null) stillSinceMs = nowMs
        val pauseEndsMs = confirmedSendAtMs?.plus(config.pauseMs)
        val pause = pauseEndsMs?.takeIf { !sendPending && nowMs < it }
        val next = if (isLow(batteryPct)) {
            lowBattery(current, nowMs, pause)
        } else {
            byState(current, nowMs, state, pause, due = pauseEndsMs != null && nowMs >= pauseEndsMs)
        }
        if (next.mode != current.mode) {
            enteredMs = nowMs
            stateAtEntry = state
            firstAcceptedMs = null
            lastAcceptedMs = null
        }
        plan = next
        return next
    }

    /** How long the movement state may be kept without an accepted observation under the current plan. */
    fun gapLimitMs(): Long {
        val current = plan ?: return config.minGapMs
        val cadenceMs = when (current.mode) {
            AcquisitionMode.PAUSED, AcquisitionMode.PROBING -> config.pauseMs
            else -> current.intervalMs ?: config.pauseMs
        }
        return maxOf(config.minGapMs, cadenceMs + config.gapMarginMs)
    }

    fun reset() {
        plan = null
        enteredMs = 0L
        stateAtEntry = null
        firstAcceptedMs = null
        lastAcceptedMs = null
        previous = null
        hint = false
        stillSinceMs = null
    }

    private fun byState(
        current: AcquisitionPlan,
        nowMs: Long,
        state: MovementState,
        pauseUntilMs: Long?,
        due: Boolean,
    ): AcquisitionPlan {
        val inModeMs = nowMs - enteredMs
        val accepted = firstAcceptedMs != null
        val settled = state != MovementState.UNKNOWN && !hint
        return when (current.mode) {
            AcquisitionMode.CHECKING -> when {
                settled && (state != stateAtEntry || acceptedSpanMs() >= config.checkEvidenceMs) ->
                    planForState(state, nowMs, pauseUntilMs)
                inModeMs >= config.checkLimitMs -> planFor(AcquisitionMode.DEFAULT, AcquisitionReason.UNSETTLED)
                else -> current
            }
            AcquisitionMode.MOVING -> when {
                state == MovementState.UNKNOWN -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.STATE_LOST)
                hint -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.POSSIBLE_STOP)
                else -> planForState(state, nowMs, pauseUntilMs)
            }
            AcquisitionMode.SETTLING -> when {
                state == MovementState.UNKNOWN -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.STATE_LOST)
                hint -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.POSSIBLE_START)
                else -> planForState(state, nowMs, pauseUntilMs)
            }
            AcquisitionMode.DEFAULT ->
                if (settled) planForState(state, nowMs, pauseUntilMs)
                else planFor(AcquisitionMode.DEFAULT, AcquisitionReason.UNSETTLED)
            AcquisitionMode.PAUSED -> when {
                due -> planFor(AcquisitionMode.PROBING, AcquisitionReason.PROBE_DUE)
                pauseUntilMs == null -> planFor(AcquisitionMode.PROBING, AcquisitionReason.SEND_PENDING)
                state != MovementState.STATIONARY -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.STATE_LOST)
                else -> paused(AcquisitionReason.STATIONARY, pauseUntilMs)
            }
            AcquisitionMode.PROBING -> when {
                accepted && hint -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.POSSIBLE_START)
                state != MovementState.STATIONARY -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.STATE_LOST)
                accepted && pauseUntilMs != null -> paused(AcquisitionReason.STATIONARY, pauseUntilMs)
                inModeMs < config.probeTimeoutMs -> current
                accepted -> planFor(AcquisitionMode.DEFAULT, AcquisitionReason.SEND_PENDING)
                else -> planFor(AcquisitionMode.CHECKING, AcquisitionReason.PROBE_MISSED)
            }
        }
    }

    private fun lowBattery(current: AcquisitionPlan, nowMs: Long, pauseUntilMs: Long?): AcquisitionPlan {
        val waitsForObservation = current.mode == AcquisitionMode.PROBING || current.mode == AcquisitionMode.DEFAULT
        val probing = current.mode == AcquisitionMode.PROBING && nowMs - enteredMs < config.probeTimeoutMs
        return when {
            pauseUntilMs != null && (firstAcceptedMs != null || !waitsForObservation) ->
                paused(AcquisitionReason.LOW_BATTERY, pauseUntilMs)
            current.mode == AcquisitionMode.PAUSED -> planFor(AcquisitionMode.PROBING, AcquisitionReason.LOW_BATTERY)
            probing -> current
            else -> planFor(AcquisitionMode.DEFAULT, AcquisitionReason.LOW_BATTERY)
        }
    }

    private fun planForState(state: MovementState, nowMs: Long, pauseUntilMs: Long?): AcquisitionPlan = when {
        state == MovementState.MOVING -> planFor(AcquisitionMode.MOVING, AcquisitionReason.MOVING)
        nowMs - (stillSinceMs ?: nowMs) < config.settleMs -> planFor(AcquisitionMode.SETTLING, AcquisitionReason.STATIONARY)
        pauseUntilMs != null -> paused(AcquisitionReason.STATIONARY, pauseUntilMs)
        else -> planFor(AcquisitionMode.DEFAULT, AcquisitionReason.SEND_PENDING)
    }

    private fun paused(reason: AcquisitionReason, untilMs: Long) =
        AcquisitionPlan(AcquisitionMode.PAUSED, reason, intervalMs = null, nextProbeAtMs = untilMs)

    private fun planFor(mode: AcquisitionMode, reason: AcquisitionReason) = AcquisitionPlan(
        mode,
        reason,
        intervalMs = when (mode) {
            AcquisitionMode.CHECKING, AcquisitionMode.PROBING -> config.checkingMs
            AcquisitionMode.MOVING, AcquisitionMode.SETTLING -> config.movingMs
            AcquisitionMode.DEFAULT -> config.defaultMs
            AcquisitionMode.PAUSED -> null
        },
    )

    private fun acceptedSpanMs(): Long = (lastAcceptedMs ?: 0L) - (firstAcceptedMs ?: 0L)

    private fun movedAway(observation: MovementObservation): Boolean {
        val from = previous ?: return false
        val distanceM = straightLineMeters(from.latitude, from.longitude, observation.latitude, observation.longitude)
        val accuracyM = (from.accuracyM ?: 0f).toDouble() + (observation.accuracyM ?: 0f)
        return distanceM > config.movedM && distanceM > accuracyM
    }

    private fun isLow(batteryPct: Int?) = batteryPct != null && batteryPct in 0 until config.lowBatteryPct
}
