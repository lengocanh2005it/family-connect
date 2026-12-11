package com.familyconnect.app.core.realtime

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * What the realtime socket tells the app (docs/contracts/realtime-hints.md). Every event means
 * "refetch over REST"; none carries the changed data itself.
 */
sealed interface RealtimeEvent {
    /** The socket is in its rooms. Hints may have been missed before it, so refetch everything on screen. */
    data object Resync : RealtimeEvent

    data class MessageCreated(val familyId: String, val conversationId: String, val messageId: String) : RealtimeEvent

    data class LocationUpdated(val familyId: String, val profileId: String) : RealtimeEvent

    data class MomentCreated(val familyId: String, val momentId: String) : RealtimeEvent

    data class NotificationCreated(val notificationId: String) : RealtimeEvent
}

/** Returns null for any frame this app version does not understand; the next [RealtimeEvent.Resync] covers it. */
internal fun parseRealtimeFrame(text: String): RealtimeEvent? {
    val frame = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return null
    return when (frame.string("event")) {
        "ready" -> RealtimeEvent.Resync
        "hint" -> (frame["data"] as? JsonObject)?.toHint()
        else -> null
    }
}

private const val HINT_VERSION = 1

private fun JsonObject.toHint(): RealtimeEvent? {
    if ((this["v"] as? JsonPrimitive)?.intOrNull != HINT_VERSION) return null
    return when (string("type")) {
        "message.created" -> RealtimeEvent.MessageCreated(
            string("familyId") ?: return null,
            string("conversationId") ?: return null,
            string("messageId") ?: return null,
        )
        "location.updated" -> RealtimeEvent.LocationUpdated(string("familyId") ?: return null, string("profileId") ?: return null)
        "moment.created" -> RealtimeEvent.MomentCreated(string("familyId") ?: return null, string("momentId") ?: return null)
        "notification.created" -> RealtimeEvent.NotificationCreated(string("notificationId") ?: return null)
        else -> null
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
