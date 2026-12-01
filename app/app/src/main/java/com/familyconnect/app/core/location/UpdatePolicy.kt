package com.familyconnect.app.core.location

import java.time.Duration

/** Inputs F29 names: speed of the fused fix, battery level and reported accuracy. Any of them can be unknown. */
internal data class UpdateInputs(
    val speedMps: Float?,
    val batteryPct: Int?,
    val accuracyMeters: Float?,
)

/** How long to wait before the next send, and a short reason the Context screen shows. */
internal data class UpdateDecision(val interval: Duration, val reason: String)

/**
 * Chooses the interval between two location sends during a sharing session (F29).
 * Must be a pure function. The adaptive policy (W3-T7 / #47) replaces [FixedUpdatePolicy] in DI.
 */
internal fun interface UpdatePolicy {
    fun next(inputs: UpdateInputs): UpdateDecision
}

/** The baseline: every 30 seconds, whatever the context. */
internal object FixedUpdatePolicy : UpdatePolicy {
    val INTERVAL: Duration = Duration.ofSeconds(30)

    override fun next(inputs: UpdateInputs) = UpdateDecision(INTERVAL, "Fixed 30 s baseline; the adaptive policy is not enabled")
}
