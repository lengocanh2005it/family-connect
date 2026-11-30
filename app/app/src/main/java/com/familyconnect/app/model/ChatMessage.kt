package com.familyconnect.app.model

import java.time.Instant

/** A location snapshot sent in chat (F18): taken once on the sender's device and never updated (T09). */
data class ChatLocation(val lat: Double, val lon: Double, val accuracyMeters: Double, val capturedAt: Instant) {
    /** The ranges `LocationSnapshotDto` accepts; anything else would be rejected with 400. */
    val isValid: Boolean
        get() = lat.isFinite() && lon.isFinite() && accuracyMeters.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0 && accuracyMeters >= 0.0
}

/** What a chat message carries. Types this app does not know become [Unsupported] instead of crashing. */
internal sealed interface ChatContent {
    data class Text(val body: String) : ChatContent
    data class Location(val location: ChatLocation) : ChatContent
    /** A photo (F18). [mediaId] is null while this device is still uploading it. */
    data class Photo(val mediaId: String?) : ChatContent
    data object Unsupported : ChatContent
}

internal data class ChatMessage(val conversationId: String, val content: ChatContent, val isMine: Boolean)
