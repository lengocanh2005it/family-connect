package com.familyconnect.app.core.location.replay

import java.util.Locale

/** A Markdown comparison table: one row per (trace, policy). */
internal object ReplayReport {
    fun markdown(results: List<ReplayResult>): String = buildString {
        appendLine("| Trace | Policy | Requests | Fixes | Sends | Delivered | Failed | Unknown s | Stale s | Err p50 m | Err p95 m | Age p50 s | Age p95 s | Age max s |")
        appendLine("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
        results.forEach { r ->
            appendLine(
                "| ${r.traceId} | ${r.policy} | ${r.requests} | ${r.observations} | ${r.attempts} | ${r.delivered} | ${r.failed} | " +
                    "${r.unknownS} | ${r.staleS} | ${f(r.medianErrorM)} | ${f(r.p95ErrorM)} | " +
                    "${f(r.medianAgeS)} | ${f(r.p95AgeS)} | ${f(r.maxAgeS)} |",
            )
        }
    }

    private fun f(value: Double) = if (value.isNaN()) "–" else String.format(Locale.ROOT, "%.1f", value)
}
