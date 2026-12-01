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
    /** Null observes at the controlled 15 s cadence (#100 alone); otherwise #101 adapts it. */
    private val acquisition: AcquisitionPolicy? = AcquisitionPolicy(),
) {
    private var shared: SharedState? = null
    private var lastAttemptMs: Long? = null
    private var lastAttemptFailed = false
    private var lastEstimate: MovementEstimate? = null
    private var lastFix: Pair<Double, Double>? = null
    private var lastObservationMs = 0L
    private var nextObservation = AcquisitionDecision(CONTROLLED_ACQUISITION, "first observation")

    /** Coordinate-free counters for Context and logs. Requests and callbacks are not GPS activations. */
    var diagnostics = SharingDiagnostics()
        private set

    /**
     * How long to wait before the next fix request: the acquisition cadence, but never past the heartbeat
     * deadline (90 s after the last acknowledged fix), so a stationary Profile is still re-sent in time.
     */
    fun nextObservationDelay(): Duration {
        val interval = nextObservation.interval
        val heartbeatInMs = shared?.let { it.atMs + policy.config.maxWaitMs - lastObservationMs } ?: return interval
        val wait = if (heartbeatInMs > 0) Duration.ofMillis(maxOf(heartbeatInMs, 1_000)) else Duration.ofMillis(policy.config.retrySpacingMs)
        return minOf(interval, wait)
    }

    /** [lat]/[lon]/[accuracyM] are null when no fix arrived at [nowMs]. */
    fun onFix(nowMs: Long, lat: Double?, lon: Double?, accuracyM: Double?): SendDecision {
        lastObservationMs = nowMs
        val decision = if (lat == null || lon == null || accuracyM == null) {
            SendDecision(false, "no fix")
        } else {
            val estimate = estimator.update(MovementFix(nowMs, lat, lon, accuracyM))
            lastEstimate = estimate
            policy.decide(nowMs, lat, lon, accuracyM, estimate, shared, lastAttemptMs, lastAttemptFailed)
        }
        val previous = lastFix
        val moved = if (lat == null || lon == null) null else previous?.let { LocalFrame.distance(it.first, it.second, lat, lon) } ?: 0.0
        if (lat != null && lon != null) lastFix = lat to lon
        val state = lastEstimate?.state ?: MovementState.UNKNOWN
        nextObservation = acquisition?.next(state, moved, accuracyM) ?: AcquisitionDecision(CONTROLLED_ACQUISITION, "controlled cadence")
        diagnostics = diagnostics.copy(
            requests = diagnostics.requests + 1,
            fixes = diagnostics.fixes + if (lat != null) 1 else 0,
            movement = state,
            cadence = nextObservation,
            lastSend = decision,
        )
        return decision
    }

    fun onResult(nowMs: Long, lat: Double, lon: Double, accuracyM: Double, acknowledged: Boolean) {
        lastAttemptMs = nowMs
        lastAttemptFailed = !acknowledged
        diagnostics = diagnostics.copy(
            attempts = diagnostics.attempts + 1,
            acknowledged = diagnostics.acknowledged + if (acknowledged) 1 else 0,
        )
        if (!acknowledged) return
        val estimate = lastEstimate
        shared = SharedState(nowMs, lat, lon, accuracyM, estimate?.state ?: MovementState.UNKNOWN, estimate?.headingDeg)
    }

    /** Snapshot of one session's counters. */
    data class SharingDiagnostics(
        val requests: Int = 0,
        val fixes: Int = 0,
        val attempts: Int = 0,
        val acknowledged: Int = 0,
        val movement: MovementState = MovementState.UNKNOWN,
        val cadence: AcquisitionDecision? = null,
        val lastSend: SendDecision? = null,
    )

    companion object {
        /** #100 compares send decisions at a controlled 15 s observation cadence (F29's moving cadence). */
        val CONTROLLED_ACQUISITION: Duration = Duration.ofSeconds(15)
    }
}
