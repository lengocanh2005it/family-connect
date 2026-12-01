package com.familyconnect.app.ui.settings.context

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private val prettyJson = Json { prettyPrint = true }

/**
 * "Copy log" export (F28). Built only from [ContextSnapshot], which holds no coordinates,
 * so the log cannot contain any. Durations are milliseconds.
 */
internal fun ContextSnapshot.toLogJson(): String = prettyJson.encodeToString(JsonObject.serializer(), toLogObject())

internal fun ContextSnapshot.toLogObject(): JsonObject = buildJsonObject {
    put("measuredAt", measuredAt.toString())
    putJsonObject("network") {
        put("online", connectivity.online)
        put("airplaneMode", connectivity.airplaneMode)
    }
    put("locationPermission", permission.name)
    put("locationServicesOn", locationServicesOn)
    putJsonObject("lastFix") {
        put("accuracyMeters", lastFixAccuracyMeters)
        put("ageMs", lastFixAge?.toMillis())
    }
    put("batteryPct", batteryPct)
    putJsonObject("ownShare") {
        when (val share = ownShare) {
            OwnShareState.Loading -> put("status", "LOADING")
            is OwnShareState.Unavailable -> {
                put("status", "UNAVAILABLE")
                put("reason", share.message)
            }
            is OwnShareState.Known -> {
                put("status", "KNOWN")
                put("serverFreshness", share.freshness.name)
                put("receivedAt", share.receivedAt?.toString())
                put("accuracyLow", share.accuracyLow)
            }
        }
    }
    // The outbox (#39) is not on this build yet.
    put("outbox", JsonNull)
    putJsonObject("updatePolicy") {
        put("mode", sendMode.name)
        put("intervalMs", update.interval.toMillis())
        put("reason", update.reason)
    }
    // F29 / W3-H7: sends against the fixed 30 s baseline, for the OS-limits report. No share ID, no coordinates.
    putJsonObject("sends") {
        val log = sendLog
        put("mode", log?.mode?.name)
        put("foregroundMs", log?.foreground?.toMillis())
        put("attempts", log?.attempts)
        put("acknowledged", log?.acknowledged)
        put("baselineSends", log?.baselineSends)
    }
    put(
        "latency",
        buildJsonArray {
            latency.forEach { row ->
                add(
                    buildJsonObject {
                        put("sample", row.label)
                        put("captureToReceiveMs", row.captureToReceive.toMillis())
                        put("receiveToRenderMs", row.receiveToRender.toMillis())
                    },
                )
            }
        },
    )
}
