package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/chat/presentation/dto (chat contract, PR #78).
// `type` stays a String: the contract says clients must tolerate unknown values.

@Serializable
data class ConversationResponse(val id: String, val familyId: String, val type: String, val createdAt: String)

@Serializable
data class SendMessageRequest(val clientMessageId: String, val body: String)

@Serializable
data class MessageResponse(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val type: String,
    val body: String? = null,
    val createdAt: String,
)

@Serializable
data class MessagePageResponse(val items: List<MessageResponse>, val nextCursor: String? = null)

/** `GET /v1/me` (OwnProfileDto). Chat only needs `id` to tell its own messages apart. */
@Serializable
data class OwnProfileResponse(val id: String, val email: String, val displayName: String)
