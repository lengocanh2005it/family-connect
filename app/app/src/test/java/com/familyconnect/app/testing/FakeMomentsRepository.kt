package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.UpdateMomentRequest
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.SavedFeed
import com.familyconnect.app.repository.momentsrepository.SavedMoment

internal const val FAMILY = "family-1"
internal val NOT_FOUND = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
internal val OFFLINE = ApiResult.Failure(ApiError.Network)

internal fun moment(id: String, authorId: String = "user-other", mediaIds: List<String> = listOf("media-$id")) =
    MomentResponse(id, FAMILY, authorId, "caption $id", null, mediaIds, "2026-12-01T08:00:00Z", "2026-12-01T08:00:00Z", "2026-12-01T08:00:00Z", ReactionSummary.NONE)

internal fun comment(id: String, authorId: String = ME, body: String = "comment $id", momentId: String = "m1") =
    CommentResponse(id, momentId, authorId, body, "2026-12-01T09:00:00Z", "2026-12-01T09:00:00Z")

/** Results are scripted per call; every call is recorded. */
internal class FakeMomentsRepository : MomentsRepository {
    var context: ApiResult<FamilyContext?> = ApiResult.Success(FamilyContext(FAMILY, ME, mapOf(ME to "Me", "user-other" to "Other")))
    val feedPages = mutableMapOf<String?, ApiResult<MomentFeedPage>>(null to ApiResult.Success(MomentFeedPage(emptyList(), null)))
    val feedCursors = mutableListOf<String?>()

    /** Upload results in order; when empty, uploads succeed with `media-<n>`. */
    val uploadResults = ArrayDeque<ApiResult<String>>()
    val uploads = mutableListOf<ByteArray>()
    var createResult: (CreateMomentRequest) -> ApiResult<MomentResponse> = { ApiResult.Success(com.familyconnect.app.testing.moment("new", ME, it.mediaIds)) }
    val creates = mutableListOf<CreateMomentRequest>()

    var momentResult: ApiResult<MomentResponse> = ApiResult.Success(com.familyconnect.app.testing.moment("m1"))
    var deleteMomentResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var editMomentResult: ApiResult<MomentResponse>? = null
    val edits = mutableListOf<Pair<String, UpdateMomentRequest>>()
    val commentPages = mutableMapOf<String?, ApiResult<CommentPage>>(null to ApiResult.Success(CommentPage(emptyList(), null)))
    var addCommentResult: (String, String) -> ApiResult<CommentResponse> = { requestId, body -> ApiResult.Success(comment("c-$requestId", body = body)) }
    val addedRequestIds = mutableListOf<String>()
    var editCommentResult: (String, String) -> ApiResult<CommentResponse> = { id, body -> ApiResult.Success(comment(id, body = body).copy(updatedAt = "2026-12-01T10:00:00Z")) }
    var deleteCommentResult: ApiResult<Unit> = ApiResult.Success(Unit)
    val deletedComments = mutableListOf<String>()
    /** Answers reaction calls; null `type` is a removal. Defaults to applying the change to [ReactionSummary.NONE]. */
    var reactionResult: suspend (momentId: String, type: ReactionType?) -> ApiResult<ReactionSummary> =
        { _, type -> ApiResult.Success(type?.let { ReactionSummary.NONE.toggled(it) } ?: ReactionSummary.NONE) }
    val reactionCalls = mutableListOf<Pair<String, ReactionType?>>()
    var photoResult: ApiResult<ByteArray> = ApiResult.Success(byteArrayOf(1))
    val photoRequests = mutableListOf<String>()

    /** The offline cache: null until a test fills it. A comment the server adds is cached here, as the real repository does. */
    var savedFeed: SavedFeed? = null
    var savedMoment: SavedMoment? = null

    override suspend fun context(familyId: String?) = context
    override suspend fun cachedFeed(familyId: String) = savedFeed
    override suspend fun cachedMoment(momentId: String) = savedMoment
    override suspend fun feed(familyId: String, cursor: String?) = feedPages.getValue(cursor).also { feedCursors += cursor }
    override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray): ApiResult<String> {
        uploads += jpeg
        return uploadResults.removeFirstOrNull() ?: ApiResult.Success("media-${uploads.size}")
    }
    override suspend fun create(familyId: String, request: CreateMomentRequest) = createResult(request).also { creates += request }
    override suspend fun moment(momentId: String) = momentResult
    override suspend fun deleteMoment(momentId: String) = deleteMomentResult
    override suspend fun editMoment(momentId: String, request: UpdateMomentRequest): ApiResult<MomentResponse> {
        edits += momentId to request
        return editMomentResult ?: momentResult
    }
    override suspend fun comments(momentId: String, cursor: String?) = commentPages.getValue(cursor)
    override suspend fun addComment(momentId: String, requestId: String, body: String) =
        addCommentResult(requestId, body).also { result ->
            addedRequestIds += requestId
            if (result is ApiResult.Success) {
                val saved = savedMoment ?: SavedMoment(com.familyconnect.app.testing.moment(momentId), CommentPage(emptyList(), null), null)
                savedMoment = saved.copy(comments = saved.comments.copy(items = saved.comments.items + result.value))
            }
        }
    override suspend fun editComment(momentId: String, commentId: String, body: String) = editCommentResult(commentId, body)
    override suspend fun deleteComment(momentId: String, commentId: String) = deleteCommentResult.also { deletedComments += commentId }
    override suspend fun setReaction(momentId: String, type: ReactionType) =
        reactionResult(momentId, type).also { reactionCalls += momentId to type }
    override suspend fun removeReaction(momentId: String) =
        reactionResult(momentId, null).also { reactionCalls += momentId to null }
    override suspend fun photo(mediaId: String) = photoResult.also { photoRequests += mediaId }
}
