package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AdaptiveSendController
import com.familyconnect.app.core.location.LocalFrame
import com.familyconnect.app.core.location.UpdateInputs
import com.familyconnect.app.core.location.UpdatePolicy
import kotlin.math.ceil

/** What a policy wants after looking at one observation: send it or not, and when to observe next. */
internal data class ReplayStep(val send: Boolean, val nextObservationInMs: Long, val reason: String)

/**
 * The replay's view of a production send loop. Implementations are thin adapters around production
 * classes, never copies of their rules. A new instance is used for every replay (no shared state).
 */
internal interface ReplayPolicy {
    /** Name and configuration, printed in every report row. */
    val config: String

    /** [obs] is null when the phone had no fix at [nowMs]. */
    fun onObservation(nowMs: Long, obs: Observation?): ReplayStep

    /** The send attempted at [sentAtMs] was acknowledged ([acked]) or failed. */
    fun onResult(sentAtMs: Long, obs: Observation, acked: Boolean) = Unit
}

/**
 * Drives a production [UpdatePolicy] like `ShareUpdateLoop` does: the start flow sends the first fix,
 * then one fresh fix per interval; a tick with no fix sends nothing and waits a full interval.
 * Not modelled: the loop's failure backoff (a failed tick retries at the policy interval).
 */
internal class IntervalReplayPolicy(private val policy: UpdatePolicy, name: String) : ReplayPolicy {
    override val config = name

    override fun onObservation(nowMs: Long, obs: Observation?): ReplayStep {
        val decision = policy.next(UpdateInputs(obs?.speedMps?.toFloat(), null, obs?.accuracyM?.toFloat()))
        return ReplayStep(obs != null, decision.interval.toMillis(), decision.reason)
    }
}

/** Drives the production [AdaptiveSendController] (estimator + event policy) exactly as the share loop does. */
internal class AdaptiveReplayPolicy(
    private val controller: AdaptiveSendController = AdaptiveSendController(),
    override val config: String = "adaptive-events",
) : ReplayPolicy {
    override fun onObservation(nowMs: Long, obs: Observation?): ReplayStep {
        val decision = controller.onFix(nowMs, obs?.lat, obs?.lon, obs?.accuracyM)
        return ReplayStep(decision.send, controller.nextObservationDelay().toMillis(), decision.reason)
    }

    override fun onResult(sentAtMs: Long, obs: Observation, acked: Boolean) =
        controller.onResult(sentAtMs, obs.lat, obs.lon, obs.accuracyM, acked)
}

/** One send the receiver saw: the actual sample (capture time and position) and when it arrived. */
internal data class Delivery(val capturedAtMs: Long, val deliveredAtMs: Long, val obs: Observation)

internal data class ReplayResult(
    val traceId: String,
    val policy: String,
    /** Fix requests the policy made, and how many returned a usable fix. */
    val requests: Int,
    val observations: Int,
    val attempts: Int,
    val delivered: Int,
    val failed: Int,
    /** Grid seconds before the receiver has any sample. Excluded from error and age statistics. */
    val unknownS: Int,
    /** Grid seconds where the receiver's sample is older than [STALE_AFTER_S] (the FRESH limit, Section 6.4). */
    val staleS: Int,
    val medianErrorM: Double,
    val p95ErrorM: Double,
    val medianAgeS: Double,
    val p95AgeS: Double,
    val maxAgeS: Double,
    val deliveries: List<Delivery>,
)

/**
 * Deterministic replay on virtual time. Same trace + same policy configuration = same result.
 *
 * Measurement contract:
 * - Evaluation grid: every whole second from the trace start to its end, inclusive; each tick weighs 1 s,
 *   so time-weighted percentiles are plain percentiles over ticks (nearest-rank).
 * - At each tick the receiver holds the delivered sample with the newest capture time (an older
 *   delayed sample never replaces a newer one). Error = distance from that sample's observed position
 *   to the truth at the tick (linear between rows). Age = tick − capture time.
 * - Denominator for error and age: ticks with a sample. Ticks before the first delivery count as unknown.
 */
internal object ReplayHarness {
    const val STALE_AFTER_S = 120

    fun run(trace: Trace, policy: ReplayPolicy): ReplayResult {
        val deliveries = mutableListOf<Delivery>()
        var requests = 0
        var observations = 0
        var attempts = 0
        var failed = 0
        var nextAt = trace.startMs
        var i = 0
        while (true) {
            while (i < trace.points.size && trace.points[i].tMs < nextAt) i++
            if (i == trace.points.size) break
            val point = trace.points[i]
            requests++
            if (point.obs != null) observations++
            val step = policy.onObservation(point.tMs, point.obs)
            if (step.send && point.obs != null) {
                attempts++
                val net = trace.network(point.tMs)
                if (net is NetworkEvent.Outage) {
                    failed++
                } else {
                    deliveries += Delivery(point.tMs, point.tMs + ((net as? NetworkEvent.Delay)?.delayMs ?: 0), point.obs)
                }
                policy.onResult(point.tMs, point.obs, acked = net !is NetworkEvent.Outage)
            }
            nextAt = point.tMs + step.nextObservationInMs.coerceAtLeast(1)
        }
        return measure(trace, policy.config, requests, observations, attempts, failed, deliveries)
    }

    private fun measure(trace: Trace, config: String, requests: Int, observations: Int, attempts: Int, failed: Int, deliveries: List<Delivery>): ReplayResult {
        val errors = mutableListOf<Double>()
        val ages = mutableListOf<Double>()
        var unknown = 0
        var stale = 0
        var tick = trace.startMs
        while (tick <= trace.endMs) {
            val held = deliveries.filter { it.deliveredAtMs <= tick }.maxByOrNull { it.capturedAtMs }
            if (held == null) {
                unknown++
            } else {
                val (lat, lon) = truthAt(trace, tick)
                errors += LocalFrame.distance(lat, lon, held.obs.lat, held.obs.lon)
                val age = (tick - held.capturedAtMs) / 1000.0
                ages += age
                if (age > STALE_AFTER_S) stale++
            }
            tick += 1000
        }
        return ReplayResult(
            trace.id, config, requests, observations, attempts, deliveries.size, failed, unknown, stale,
            percentile(errors, 0.5), percentile(errors, 0.95), percentile(ages, 0.5), percentile(ages, 0.95),
            ages.maxOrNull() ?: Double.NaN, deliveries,
        )
    }

    private fun truthAt(trace: Trace, tMs: Long): Pair<Double, Double> {
        val after = trace.points.indexOfFirst { it.tMs >= tMs }
        val b = trace.points[after]
        if (b.tMs == tMs || after == 0) return b.truthLat to b.truthLon
        val a = trace.points[after - 1]
        val f = (tMs - a.tMs).toDouble() / (b.tMs - a.tMs)
        return (a.truthLat + f * (b.truthLat - a.truthLat)) to (a.truthLon + f * (b.truthLon - a.truthLon))
    }

    /** Nearest-rank percentile; NaN when there is no value. */
    fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        return sorted[(ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
    }
}
