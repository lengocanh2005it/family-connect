package com.familyconnect.app.core.realtime

import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * A server hint from `docs/contracts/realtime-hints.md`: ids and a time only.
 * On a hint the app refetches over REST; a hint never replaces a REST read.
 */
sealed interface Hint {
    val occurredAt: Instant

    data class MessageCreated(
        val familyId: String,
        val conversationId: String,
        val messageId: String,
        override val occurredAt: Instant,
    ) : Hint

    /** [profileId] is the person whose location changed. */
    data class LocationUpdated(
        val familyId: String,
        val profileId: String,
        override val occurredAt: Instant,
    ) : Hint

    data class MomentCreated(
        val familyId: String,
        val momentId: String,
        override val occurredAt: Instant,
    ) : Hint

    data class NotificationCreated(
        val notificationId: String,
        override val occurredAt: Instant,
    ) : Hint
}

/** One text frame from `/v1/realtime`. */
sealed interface RealtimeFrame {
    /** The socket is in its rooms: refetch everything visible. */
    data object Ready : RealtimeFrame

    data class HintFrame(val hint: Hint) : RealtimeFrame

    /** Unknown event, hint type or hint version (`data.v`), or a malformed frame. Ignored for forward compatibility. */
    data object Ignored : RealtimeFrame
}

object RealtimeFrameParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): RealtimeFrame = try {
        val root = json.parseToJsonElement(text).jsonObject
        when (root.string("event")) {
            "ready" -> RealtimeFrame.Ready
            "hint" -> (root["data"] as? JsonObject)?.toHint()?.let(RealtimeFrame::HintFrame) ?: RealtimeFrame.Ignored
            else -> RealtimeFrame.Ignored
        }
    } catch (_: SerializationException) {
        RealtimeFrame.Ignored
    } catch (_: IllegalArgumentException) {
        RealtimeFrame.Ignored
    } catch (_: DateTimeParseException) {
        RealtimeFrame.Ignored
    }

    /** The hint payload version this app reads (`data.v`); other versions are ignored. */
    const val HINT_VERSION = 1

    private fun JsonObject.toHint(): Hint? {
        val version = this["v"] as? JsonPrimitive
        if (version == null || version.isString || version.content != HINT_VERSION.toString()) return null
        val at = string("occurredAt")?.let(Instant::parse) ?: return null
        return when (string("type")) {
            "message.created" -> Hint.MessageCreated(
                familyId = string("familyId") ?: return null,
                conversationId = string("conversationId") ?: return null,
                messageId = string("messageId") ?: return null,
                occurredAt = at,
            )
            "location.updated" -> Hint.LocationUpdated(
                familyId = string("familyId") ?: return null,
                profileId = string("profileId") ?: return null,
                occurredAt = at,
            )
            "moment.created" -> Hint.MomentCreated(
                familyId = string("familyId") ?: return null,
                momentId = string("momentId") ?: return null,
                occurredAt = at,
            )
            "notification.created" -> Hint.NotificationCreated(
                notificationId = string("notificationId") ?: return null,
                occurredAt = at,
            )
            else -> null
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
