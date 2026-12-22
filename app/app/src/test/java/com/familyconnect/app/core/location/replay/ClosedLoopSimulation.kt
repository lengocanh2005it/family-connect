package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AcquisitionPlan
import com.familyconnect.app.core.location.AcquisitionPlanner
import com.familyconnect.app.core.location.EventAction
import com.familyconnect.app.core.location.EventUpdatePolicy
import com.familyconnect.app.core.location.MovementEstimator
import com.familyconnect.app.core.location.MovementState
import com.familyconnect.app.core.location.straightLineMeters

internal class ClosedLoopResult(
    val receivedMs: List<Long>,
    val usable: Int,
    val requestedSeconds: Int,
    val attemptedMs: List<Long>,
    val confirmedMs: List<Long>,
    val states: List<Pair<Long, MovementState>>,
    val plans: List<Pair<Long, AcquisitionPlan>>,
    val positionErrorM: Percentiles?,
)

/** Observations reach the production classes only while location is requested (issue #101). */
internal object ClosedLoopSimulation {
    const val STEP_MS = 1_000L
    const val FIRST_FIX_MS = 3_000L
    const val ANSWER_MS = 1_000L
    private const val FIXED_INTERVAL_MS = 5_000L
    private const val FIXED_GAP_MS = 30_000L

    /** [adaptive] false keeps asking every 5 s, as before issue #101. */
    fun run(journey: ReplayFixture, adaptive: Boolean): ClosedLoopResult {
        var nowMs = 0L
        fun battery() = ReplayRunner.batteryAt(journey.battery, nowMs)
        val planner = if (adaptive) AcquisitionPlanner() else null
        val estimator = MovementEstimator(gapLimitMs = { planner?.gapLimitMs() ?: FIXED_GAP_MS }) { nowMs }
        val policy = EventUpdatePolicy()
        val fixes = journey.observations.associateBy { it.tMs }

        val receivedMs = mutableListOf<Long>()
        val attemptedMs = mutableListOf<Long>()
        val confirmedMs = mutableListOf<Long>()
        val states = mutableListOf<Pair<Long, MovementState>>()
        val plans = mutableListOf<Pair<Long, AcquisitionPlan>>()
        val errors = mutableListOf<Double>()
        var usable = 0
        var requestedSeconds = 0
        var intervalMs: Long? = planner?.start(0, battery())?.also { plans += 0L to it }?.intervalMs ?: FIXED_INTERVAL_MS
        var nextFixMs = FIRST_FIX_MS
        var pending: Observation? = null
        var sentAtMs: Long? = null
        var shown: Observation? = null

        while (nowMs <= journey.durationMs) {
            sentAtMs?.takeIf { nowMs >= it + ANSWER_MS }?.let { sentAt ->
                val sample = checkNotNull(pending)
                sentAtMs = null
                if (ReplayRunner.windowAt(journey.network, NetworkEventType.OUTAGE, sentAt) != null) {
                    policy.failed()
                } else {
                    policy.acknowledged(sample.lat, sample.lon, sample.accuracyM)
                    confirmedMs += nowMs
                    pending = null
                    shown = sample
                }
            }

            val requested = intervalMs
            val fix = if (requested != null && nowMs >= nextFixMs) fixes[nowMs] else null
            if (requested != null && fix != null) {
                nextFixMs = nowMs + requested
                receivedMs += nowMs
                val observation = fix.toMovementObservation()
                val reading = estimator.observe(observation)
                planner?.observed(observation, reading)
                if (reading.lastObservationMs == nowMs) usable++
                if (sentAtMs == null) {
                    val decision = policy.decide(
                        observation,
                        reading,
                        sinceStartMs = nowMs,
                        sinceAckMs = confirmedMs.lastOrNull()?.let { nowMs - it },
                        pendingAgeMs = pending?.let { nowMs - it.tMs },
                        batteryPct = battery(),
                    )
                    if (decision.action != EventAction.HOLD) {
                        val retry = decision.action == EventAction.RETRY
                        if (!retry) pending = fix
                        policy.attemptStarted(observation, reading, retry)
                        attemptedMs += nowMs
                        sentAtMs = nowMs
                    }
                }
            }

            val state = estimator.reading().state
            if (states.lastOrNull()?.second != state) states += nowMs to state
            if (planner != null) {
                val plan = planner.update(nowMs, state, confirmedMs.lastOrNull(), pending != null, battery())
                if (plan != plans.last().second) plans += nowMs to plan
                if (plan.intervalMs != intervalMs) {
                    intervalMs = plan.intervalMs
                    nextFixMs = nowMs + FIRST_FIX_MS
                }
            }
            if (intervalMs != null) requestedSeconds++
            shown?.let {
                val truth = ReplayRunner.truthAt(journey.truth, nowMs)
                errors += straightLineMeters(truth.lat, truth.lon, it.lat, it.lon)
            }
            nowMs += STEP_MS
        }
        val error = if (errors.isEmpty()) null else Percentiles(
            ReplayRunner.round(ReplayRunner.percentile(errors, 0.5)),
            ReplayRunner.round(ReplayRunner.percentile(errors, 0.95)),
        )
        return ClosedLoopResult(receivedMs, usable, requestedSeconds, attemptedMs, confirmedMs, states, plans, error)
    }
}
