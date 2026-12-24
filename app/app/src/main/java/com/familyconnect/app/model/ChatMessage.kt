package com.familyconnect.app.model

import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant

internal enum class MessageStatus { PENDING, QUEUED, FAILED, SENT }

/**
 * One chat message. [id] and [createdAt] are null until the server stores it;
 * [clientMessageId] is the idempotency key and links a pending copy to the stored one.
 * [senderId] always comes from the server, never from what the client claimed.
 */
internal data class ChatMessage(
    val id: String?,
    val clientMessageId: String,
    val text: String,
    val isMine: Boolean,
    val createdAt: Instant?,
    val status: MessageStatus,
    val senderId: String,
    val failureReason: String? = null,
    val location: LocationSnapshotDto? = null,
    /** The photo of a PHOTO message, uploaded already; null for other types. */
    val mediaId: String? = null,
    val isHelp: Boolean = false,
    val placeholder: UiText? = null,
)
