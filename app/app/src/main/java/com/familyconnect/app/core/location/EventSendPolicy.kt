package com.familyconnect.app.core.location

import kotlin.math.abs

/** A fix the receiver has acknowledged, with the movement estimate at that moment. */
internal data class SharedState(
    val atMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val movement: MovementState,
    val headingDeg: Double?,
)

internal data class SendDecision(val send: Boolean, val reason: String)

/**
 * Parameters frozen before the replay comparison (#100). Later tuning uses separate fixtures.
 * - [maxWaitMs] 90 s: the F29 cap, so a receiver normally keeps FRESH (2 min); best effort, not a promise.
 * - [minSpacingMs] 5 s: no send storm even if every check fires.
 * - [retrySpacingMs] 15 s: after a failed upload, wait before trying again with a newer fix.
 * - [deviationM] 50 m: about half a street block; jitter rarely exceeds it once accuracy is subtracted.
 * - [turnDeg] 45° with [turnMinDistanceM] 15 m: a real change of direction, not heading noise.
 * - [poorAccuracyM] 50 m: worse fixes are only sent by the heartbeat.
 */
internal data class SendConfig(
    val maxWaitMs: Long = 90_000,
    val minSpacingMs: Long = 5_000,
    val retrySpacingMs: Long = 15_000,
    val deviationM: Double = 50.0,
    val turnDeg: Double = 45.0,
    val turnMinDistanceM: Double = 15.0,
    val poorAccuracyM: Double = 50.0,
)

/**
 * Decides whether to publish one actual fix during a share (#100). A pure function: the caller keeps the
 * acknowledged state and the time of the last attempt. Precedence, first match wins:
 * 1. nothing acknowledged yet → send (the first usable fix), unless a failed attempt is too recent;
 * 2. the last attempt is too recent → hold;
 * 3. [SendConfig.maxWaitMs] since the last acknowledged fix → send (heartbeat), even a poor fix;
 * 4. poor accuracy → hold;
 * 5. started moving, or stopped after moving → send;
 * 6. moved more than the deviation (and more than both accuracies together) → send;
 * 7. moving and turned by more than [SendConfig.turnDeg] → send;
 * 8. otherwise hold.
 */
internal class EventSendPolicy(val config: SendConfig = SendConfig()) {
    fun decide(
        nowMs: Long,
        lat: Double,
        lon: Double,
        accuracyM: Double,
        movement: MovementEstimate,
        shared: SharedState?,
        lastAttemptMs: Long?,
        lastAttemptFailed: Boolean,
    ): SendDecision {
        val spacing = if (lastAttemptFailed) config.retrySpacingMs else config.minSpacingMs
        val tooSoon = lastAttemptMs != null && nowMs - lastAttemptMs < spacing
        if (shared == null) return if (tooSoon) hold("first fix: retrying soon") else send("first fix")
        if (tooSoon) return hold(if (lastAttemptFailed) "retrying after a failed send" else "last send too recent")
        val waited = nowMs - shared.atMs
        if (waited >= config.maxWaitMs) return send("heartbeat: ${waited / 1000} s since the last shared fix")
        if (accuracyM > config.poorAccuracyM) return hold("poor accuracy (${accuracyM.toInt()} m)")
        val state = movement.state
        if (state == MovementState.MOVING && shared.movement != MovementState.MOVING) return send("started moving")
        if (state == MovementState.STATIONARY && shared.movement == MovementState.MOVING) return send("stopped")
        val moved = LocalFrame.distance(shared.lat, shared.lon, lat, lon)
        if (moved > maxOf(config.deviationM, accuracyM + shared.accuracyM)) return send("moved ${moved.toInt()} m")
        val turn = turn(movement.headingDeg, shared.headingDeg)
        if (state == MovementState.MOVING && turn != null && turn > config.turnDeg && moved >= config.turnMinDistanceM) {
            return send("turned ${turn.toInt()}°")
        }
        return hold("within ${config.deviationM.toInt()} m of the last shared fix")
    }

    private fun turn(now: Double?, before: Double?): Double? {
        if (now == null || before == null) return null
        val d = abs(now - before) % 360
        return if (d > 180) 360 - d else d
    }

    private fun send(reason: String) = SendDecision(true, reason)
    private fun hold(reason: String) = SendDecision(false, reason)
}
