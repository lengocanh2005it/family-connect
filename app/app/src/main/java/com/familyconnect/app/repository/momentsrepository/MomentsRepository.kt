package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.dto.UpdateMomentRequest
import com.familyconnect.app.repository.FamilyContext
import java.time.Instant

/** The cached feed pages of a family, newest first, and when the server last answered for them. */
data class SavedFeed(val page: MomentFeedPage, val savedAt: Instant)

/** A cached moment with the comments loaded for it; [savedAt] is null when its comments were never fetched. */
data class SavedMoment(val moment: MomentResponse, val comments: CommentPage, val savedAt: Instant?)

/**
 * Moments, comments and reactions. Reads are saved in the offline cache on the way through (#38), so a
 * screen can show [cachedFeed] or [cachedMoment] first and then refresh. A 404 means the caller lost
 * access: the family's moments, or that moment, are deleted from the cache.
 */
interface MomentsRepository {
    /** The context of [familyId], or of the caller's first family when null. Success(null) when not in any. */
    suspend fun context(familyId: String? = null): ApiResult<FamilyContext?>

    /** The feed as last cached, or null when it was never fetched. */
    suspend fun cachedFeed(familyId: String): SavedFeed?

    /** The moment and its comments as last cached, or null when the moment is not cached. */
    suspend fun cachedMoment(momentId: String): SavedMoment?

    /** One feed page, newest first. Pass the previous page's `nextCursor` for older moments. */
    suspend fun feed(familyId: String, cursor: String?): ApiResult<MomentFeedPage>

    /** Uploads one JPEG to the family's private storage (#32) and returns its media id. */
    suspend fun uploadPhoto(familyId: String, jpeg: ByteArray): ApiResult<String>

    /** Idempotent by `request.requestId`: a retry returns the first moment. */
    suspend fun create(familyId: String, request: CreateMomentRequest): ApiResult<MomentResponse>
    suspend fun moment(momentId: String): ApiResult<MomentResponse>

    /** Author only (403 for another member). Changes caption and place; the saved copy is updated. */
    suspend fun editMoment(momentId: String, request: UpdateMomentRequest): ApiResult<MomentResponse>
    suspend fun deleteMoment(momentId: String): ApiResult<Unit>

    /** One page of comments, oldest first. Pass the previous page's `nextCursor` for newer ones. */
    suspend fun comments(momentId: String, cursor: String?): ApiResult<CommentPage>

    /** Idempotent by [requestId]. */
    suspend fun addComment(momentId: String, requestId: String, body: String): ApiResult<CommentResponse>
    suspend fun editComment(momentId: String, commentId: String, body: String): ApiResult<CommentResponse>
    suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit>

    /** Adds or changes my one reaction; returns the moment's counts after the change. Idempotent. */
    suspend fun setReaction(momentId: String, type: ReactionType): ApiResult<ReactionSummary>

    /** Removes my reaction; removing none is fine. */
    suspend fun removeReaction(momentId: String): ApiResult<ReactionSummary>

    /** The bytes of a photo, through the authenticated client. Shares the chat's in-memory cache. */
    suspend fun photo(mediaId: String): ApiResult<ByteArray>
}
