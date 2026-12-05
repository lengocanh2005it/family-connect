package com.familyconnect.app.core.location

import java.time.Duration
import javax.inject.Inject

internal data class UpdateContext(
    val speedMps: Float? = null,
    val batteryPct: Int? = null,
    val accuracyM: Float? = null,
)

internal data class UpdateDecision(val interval: Duration, val reason: String)

internal fun interface UpdatePolicy {
    fun next(context: UpdateContext): UpdateDecision
}

internal class FixedUpdatePolicy @Inject constructor() : UpdatePolicy {
    override fun next(context: UpdateContext) = DEFAULT

    companion object {
        val DEFAULT = UpdateDecision(Duration.ofSeconds(30), "default")
    }
}
