package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/chat/presentation/dto (PRs #122, #123, #134) and the family DTOs it needs.
// `type` stays a String: the contract says clients must tolerate unknown values.

@Serializable
data class ConversationResponse(val id: String, val familyId: String, val type: String, val createdAt: String)

/** A DIRECT conversation (F17), with the other participant's profile ID. */
@Serializable
data class DirectConversationResponse(
    val id: String,
    val familyId: String,
    val type: String,
    val createdAt: String,
    val peerUserId: String,
)

@Serializable
data class OpenDirectConversationRequest(val userId: String)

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

/** `GET /v1/families` (MyFamilyDto). */
@Serializable
data class MyFamilyResponse(val id: String, val name: String, val role: String)

/** `GET /v1/families/{id}/members` (FamilyMemberDto). */
@Serializable
data class FamilyMemberResponse(val userId: String, val displayName: String, val role: String)
