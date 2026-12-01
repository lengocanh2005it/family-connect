package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.FamilyContext

interface MomentsRepository {
    /** The context of [familyId], or of the caller's first family when null. Success(null) when not in any. */
    suspend fun context(familyId: String? = null): ApiResult<FamilyContext?>

    /** One feed page, newest first. Pass the previous page's `nextCursor` for older moments. */
    suspend fun feed(familyId: String, cursor: String?): ApiResult<MomentFeedPage>

    /** Uploads one JPEG to the family's private storage (#32) and returns its media id. */
    suspend fun uploadPhoto(familyId: String, jpeg: ByteArray): ApiResult<String>

    /** Idempotent by `request.requestId`: a retry returns the first moment. */
    suspend fun create(familyId: String, request: CreateMomentRequest): ApiResult<MomentResponse>
    suspend fun moment(momentId: String): ApiResult<MomentResponse>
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
