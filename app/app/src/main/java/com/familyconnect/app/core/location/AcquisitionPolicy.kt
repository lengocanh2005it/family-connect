package com.familyconnect.app.core.location

import java.time.Duration

/** How long to wait before asking for the next fix, and why (shown on Context, logged without coordinates). */
internal data class AcquisitionDecision(val interval: Duration, val reason: String)

/**
 * Experiment constants frozen before evaluation (#101), the F29 15/30/90 s cadences:
 * - [moving] 15 s: a walker covers about 20 m, under the 50 m send deviation, so turns are not missed.
 * - [unknown] 30 s: the fixed baseline's cadence while the estimator has no evidence or a fix was missing.
 * - [stationary] 90 s: the longest wait; it is also the heartbeat, so a still Profile is re-observed and
 *   re-sent within 90 s. Observation is never switched off.
 * - [probeDeviationM] 30 m (plus the fix accuracy): a stationary fix this far from the previous fix
 *   probes at the moving cadence until the estimator confirms or rejects movement.
 * The fused priority is not lowered while stationary: with a 90 s heartbeat every stationary
 * observation is also a send, and a coarse fix there would degrade what the receiver sees.
 */
internal data class AcquisitionConfig(
    val moving: Duration = Duration.ofSeconds(15),
    val unknown: Duration = Duration.ofSeconds(30),
    val stationary: Duration = Duration.ofSeconds(90),
    val probeDeviationM: Double = 30.0,
)

/** Chooses the observation cadence from the movement state. Pure; separate from send decisions. */
internal class AcquisitionPolicy(private val config: AcquisitionConfig = AcquisitionConfig()) {
    /**
     * [movedM] is the distance from the previous fix and [accuracyM] the new fix's accuracy; both are null
     * when this observation returned no fix.
     */
    fun next(state: MovementState, movedM: Double?, accuracyM: Double?): AcquisitionDecision {
        val decision = when {
            movedM == null || accuracyM == null -> AcquisitionDecision(config.unknown, "no fix: trying again sooner")
            state == MovementState.STATIONARY && movedM > config.probeDeviationM + accuracyM ->
                AcquisitionDecision(config.moving, "possible movement: probing")
            state == MovementState.MOVING -> AcquisitionDecision(config.moving, "moving")
            state == MovementState.STATIONARY -> AcquisitionDecision(config.stationary, "stationary")
            else -> AcquisitionDecision(config.unknown, "default: movement unknown")
        }
        return decision.copy(interval = minOf(decision.interval, MAX_INTERVAL))
    }

    companion object {
        /** F29: never wait longer than 90 s for a fix while sharing in the foreground. */
        val MAX_INTERVAL: Duration = Duration.ofSeconds(90)
    }
}
