package com.familyconnect.app.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Mirrors api/src/modules/moments/presentation/dto (draft PRs #176, #177, #178, #185). Times are ISO-8601 strings.

/**
 * `MomentPlaceDto` (request) and `MomentPlaceResponseDto`: a place the author chose (F13). The server
 * stores it as given and never marks it verified. Send [lat] and [lon] together or both null.
 */
@Serializable
data class MomentPlaceDto(val label: String, val lat: Double?, val lon: Double?)

/** `POST /v1/families/{id}/moments`. `momentAt` is left out: the server uses now. */
/**
 * `PATCH /v1/moments/{id}` (`UpdateMomentDto`). Both fields are always sent: null removes the caption or
 * the place. `momentAt` is left out, so the time stays. Photos cannot change.
 */
@Serializable
data class UpdateMomentRequest(val caption: String?, val place: MomentPlaceDto?)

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
    /** Counts and the caller's own reaction (W3-H6, #185). */
    val reactions: ReactionSummary,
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

/** `ReactionType`: the reactions a member can leave on a moment (F14). */
@Serializable
enum class ReactionType { LIKE, LOVE, HAHA, WOW, SAD }

/** `ReactionCountsDto`: how many members chose each type. Every type is present. */
@Serializable
data class ReactionCounts(
    @SerialName("LIKE") val like: Int,
    @SerialName("LOVE") val love: Int,
    @SerialName("HAHA") val haha: Int,
    @SerialName("WOW") val wow: Int,
    @SerialName("SAD") val sad: Int,
) {
    operator fun get(type: ReactionType): Int = when (type) {
        ReactionType.LIKE -> like
        ReactionType.LOVE -> love
        ReactionType.HAHA -> haha
        ReactionType.WOW -> wow
        ReactionType.SAD -> sad
    }

    /** These counts with [delta] added to [type], never below zero. */
    fun plus(type: ReactionType, delta: Int): ReactionCounts {
        val value = (this[type] + delta).coerceAtLeast(0)
        return when (type) {
            ReactionType.LIKE -> copy(like = value)
            ReactionType.LOVE -> copy(love = value)
            ReactionType.HAHA -> copy(haha = value)
            ReactionType.WOW -> copy(wow = value)
            ReactionType.SAD -> copy(sad = value)
        }
    }

    companion object {
        val ZERO = ReactionCounts(0, 0, 0, 0, 0)
    }
}

/** `ReactionSummaryDto`: returned by `PUT` and `DELETE /v1/moments/{id}/reaction`, and on every moment. */
@Serializable
data class ReactionSummary(val counts: ReactionCounts, val myReaction: ReactionType?) {
    /** Tapping [type]: the same type removes my reaction, another type replaces it. One per member (F14). */
    fun toggled(type: ReactionType): ReactionSummary {
        val withoutMine = myReaction?.let { counts.plus(it, -1) } ?: counts
        return if (myReaction == type) ReactionSummary(withoutMine, null)
        else ReactionSummary(withoutMine.plus(type, 1), type)
    }

    companion object {
        val NONE = ReactionSummary(ReactionCounts.ZERO, null)
    }
}

/** `PUT /v1/moments/{id}/reaction`. */
@Serializable
data class SetReactionRequest(val type: ReactionType)
