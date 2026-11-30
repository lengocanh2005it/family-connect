package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/chat/presentation/dto (PRs #122, #123, #134, #150) and the family DTOs it needs.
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

/** Message types of the contract (`MESSAGE_TYPES` in send-message.dto.ts). Responses may carry others. */
object MessageType {
    const val TEXT = "TEXT"
    const val LOCATION = "LOCATION"
    const val PHOTO = "PHOTO"
}

/** `LocationSnapshotDto`: a location taken once on the sender's device (F18), never updated (T09). */
@Serializable
data class LocationSnapshotDto(
    val lat: Double,
    val lon: Double,
    /** Horizontal accuracy radius in metres. */
    val accuracy: Double,
    /** ISO-8601. At most 5 minutes ahead of the server clock, otherwise 400. */
    val capturedAt: String,
)

/**
 * `SendMessageDto`. [type] picks the payload: [body] for TEXT, [location] for LOCATION, [mediaId]
 * for PHOTO. Null fields are not sent; an omitted [type] means TEXT.
 */
@Serializable
data class SendMessageRequest(
    val clientMessageId: String,
    val type: String? = null,
    val body: String? = null,
    val location: LocationSnapshotDto? = null,
    val mediaId: String? = null,
)

@Serializable
data class MessageResponse(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val type: String,
    val body: String? = null,
    val createdAt: String,
    /** The snapshot for LOCATION, null for other types. */
    val location: LocationSnapshotDto? = null,
    /** The photo for PHOTO, null for other types. Download it with `GET /v1/media/{mediaId}` (bearer token). */
    val mediaId: String? = null,
)

/** `MediaResponseDto` of `POST /v1/families/{id}/media` (#32). The file has no public URL. */
@Serializable
data class MediaResponse(
    val id: String,
    val familyId: String,
    val uploaderId: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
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
