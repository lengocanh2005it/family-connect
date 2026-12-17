package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.CommentPage
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.model.ReactionType
import kotlinx.coroutines.flow.StateFlow

internal interface MomentsRepository {
    val moments: StateFlow<List<Moment>>

    val hasMore: Boolean

    val myProfileId: StateFlow<String?>

    suspend fun refresh(familyId: String): ApiResult<Unit>

    fun clear()

    suspend fun restoreMoment(momentId: String, familyId: String): ApiResult<Unit>

    suspend fun loadMore(): ApiResult<Unit>

    /** Optimistically sets the caller's reaction (null removes it); rolls back on failure. Extra calls while one is in flight for the same moment are dropped. */
    suspend fun setReaction(momentId: String, reaction: ReactionType?): ApiResult<Unit>

    suspend fun updateMoment(momentId: String, edit: MomentEdit): ApiResult<Moment>

    suspend fun deleteMoment(momentId: String): ApiResult<Unit>

    suspend fun loadComments(momentId: String, cursor: String? = null): ApiResult<CommentPage>

    suspend fun addComment(momentId: String, body: String, clientCommentId: String? = null): ApiResult<MomentComment>

    suspend fun editComment(commentId: String, body: String): ApiResult<MomentComment>

    suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit>
}
