package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.CreateCommentRequest
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.dto.UpdateCommentRequest
import com.familyconnect.app.dto.UpdateMomentRequest

/** The moments, comments and reactions routes (F11–F14). Photos go through the media routes of `ChatApi`. */
interface MomentsApi {
    suspend fun createMoment(familyId: String, request: CreateMomentRequest): ApiResult<MomentResponse>
    suspend fun feed(familyId: String, cursor: String?, limit: Int?): ApiResult<MomentFeedPage>
    suspend fun moment(momentId: String): ApiResult<MomentResponse>
    suspend fun editMoment(momentId: String, request: UpdateMomentRequest): ApiResult<MomentResponse>
    suspend fun deleteMoment(momentId: String): ApiResult<Unit>
    suspend fun comments(momentId: String, cursor: String?, limit: Int?): ApiResult<CommentPage>
    suspend fun addComment(momentId: String, request: CreateCommentRequest): ApiResult<CommentResponse>
    suspend fun editComment(momentId: String, commentId: String, request: UpdateCommentRequest): ApiResult<CommentResponse>
    suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit>
    suspend fun setReaction(momentId: String, type: ReactionType): ApiResult<ReactionSummary>
    suspend fun removeReaction(momentId: String): ApiResult<ReactionSummary>
}
