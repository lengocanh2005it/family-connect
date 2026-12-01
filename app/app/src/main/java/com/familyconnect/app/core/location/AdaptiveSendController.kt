package com.familyconnect.app.core.location

import java.time.Duration

/** How [ShareUpdateLoop] chooses sends. The fixed baseline stays the default; adaptive is opt-in (F29). */
internal enum class ShareSendMode { FIXED_INTERVAL, ADAPTIVE }

/**
 * The adaptive sender for one share session: every observed fix goes through the [MovementEstimator],
 * then [EventSendPolicy] decides. Holds only this session's state; create a new one for every share.
 * Times are monotonic milliseconds from the caller's clock. The shared state moves only on an
 * acknowledged send, so a failed upload never pretends the receiver has the new fix.
 */
internal class AdaptiveSendController(
    private val policy: EventSendPolicy = EventSendPolicy(),
    private val estimator: MovementEstimator = MovementEstimator(),
) {
    private var shared: SharedState? = null
    private var lastAttemptMs: Long? = null
    private var lastAttemptFailed = false
    private var lastEstimate: MovementEstimate? = null

    /** The last decision, for diagnostics (Context screen, logs). Coordinate-free. */
    var lastDecision: SendDecision? = null
        private set

    /** Observation cadence while sending adaptively. #101 replaces this with movement-based acquisition. */
    fun nextObservationDelay(): Duration = CONTROLLED_ACQUISITION

    /** [lat]/[lon]/[accuracyM] are null when no fix arrived at [nowMs]. */
    fun onFix(nowMs: Long, lat: Double?, lon: Double?, accuracyM: Double?): SendDecision {
        val decision = if (lat == null || lon == null || accuracyM == null) {
            SendDecision(false, "no fix")
        } else {
            val estimate = estimator.update(MovementFix(nowMs, lat, lon, accuracyM))
            lastEstimate = estimate
            policy.decide(nowMs, lat, lon, accuracyM, estimate, shared, lastAttemptMs, lastAttemptFailed)
        }
        lastDecision = decision
        return decision
    }

    fun onResult(nowMs: Long, lat: Double, lon: Double, accuracyM: Double, acknowledged: Boolean) {
        lastAttemptMs = nowMs
        lastAttemptFailed = !acknowledged
        if (!acknowledged) return
        val estimate = lastEstimate
        shared = SharedState(nowMs, lat, lon, accuracyM, estimate?.state ?: MovementState.UNKNOWN, estimate?.headingDeg)
    }

    companion object {
        /** #100 compares send decisions at a controlled 15 s observation cadence (F29's moving cadence). */
        val CONTROLLED_ACQUISITION: Duration = Duration.ofSeconds(15)
    }
}
