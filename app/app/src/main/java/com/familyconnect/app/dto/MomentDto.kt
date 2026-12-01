package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/moments/presentation/dto (draft PRs #176, #177, #178). Times are ISO-8601 strings.

/**
 * `MomentPlaceDto` (request) and `MomentPlaceResponseDto`: a place the author chose (F13). The server
 * stores it as given and never marks it verified. Send [lat] and [lon] together or both null.
 */
@Serializable
data class MomentPlaceDto(val label: String, val lat: Double?, val lon: Double?)

/** `POST /v1/families/{id}/moments`. `momentAt` is left out: the server uses now. */
@Serializable
data class CreateMomentRequest(
    /** One UUID per Post tap, reused on every retry. */
    val requestId: String,
    /** 1–10 media ids from `POST /v1/families/{id}/media`, in display order. */
    val mediaIds: List<String>,
    val caption: String? = null,
    val place: MomentPlaceDto? = null,
)

@Serializable
data class MomentResponse(
    val id: String,
    val familyId: String,
    val authorId: String,
    val caption: String?,
    val place: MomentPlaceDto?,
    /** Load each with `GET /v1/media/{id}` and the Authorization header. */
    val mediaIds: List<String>,
    val momentAt: String,
    val createdAt: String,
    val updatedAt: String,
)

/** `GET /v1/families/{id}/moments`: newest first. */
@Serializable
data class MomentFeedPage(val items: List<MomentResponse>, val nextCursor: String?)

/** `POST /v1/moments/{id}/comments`. */
@Serializable
data class CreateCommentRequest(val requestId: String, val body: String)

/** `PATCH /v1/moments/{id}/comments/{commentId}`. */
@Serializable
data class UpdateCommentRequest(val body: String)

@Serializable
data class CommentResponse(
    val id: String,
    val momentId: String,
    val authorId: String,
    val body: String,
    val createdAt: String,
    val updatedAt: String,
)

/** `GET /v1/moments/{id}/comments`: oldest first; `nextCursor` gives newer comments. */
@Serializable
data class CommentPage(val items: List<CommentResponse>, val nextCursor: String?)
