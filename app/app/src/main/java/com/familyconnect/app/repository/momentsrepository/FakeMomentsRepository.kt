package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.CommentPage
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.model.ReactionType
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** In-memory [MomentsRepository] for Compose previews and unit tests. */
internal class FakeMomentsRepository(
    initialPages: Map<String?, Pair<List<Moment>, String?>> = mapOf(null to (sampleMoments() to null)),
    profileId: String? = "user-1",
) : MomentsRepository {
    private val _moments = MutableStateFlow<List<Moment>>(emptyList())
    override val moments: StateFlow<List<Moment>> = _moments.asStateFlow()

    private val _myProfileId = MutableStateFlow(profileId)
    override val myProfileId: StateFlow<String?> = _myProfileId.asStateFlow()

    var pages: Map<String?, Pair<List<Moment>, String?>> = initialPages
    var refreshError: ApiError? = null
    var loadMoreError: ApiError? = null
    var deleteError: ApiError? = null

    val refreshCalls = mutableListOf<String>()
    val loadMoreCursors = mutableListOf<String?>()
    val deletedIds = mutableListOf<String>()

    private val fakeComments = mutableMapOf<String, MutableList<MomentComment>>()
    private var fakeCommentCounter = 0

    init {
        fakeComments["preview-1"] = mutableListOf(
            MomentComment(
                id = "preview-comment-1",
                momentId = "preview-1",
                authorId = "user-1",
                authorName = "Minh",
                text = "Chiều đẹp quá!",
                createdAt = Instant.parse("2026-12-02T09:05:00Z"),
            ),
            MomentComment(
                id = "preview-comment-2",
                momentId = "preview-1",
                authorId = "user-2",
                authorName = "Gia đình",
                text = "Cuối tuần mình quay lại nhé.",
                createdAt = Instant.parse("2026-12-02T09:10:00Z"),
            ),
        )
    }

    private var nextCursor: String? = null
    override val hasMore: Boolean get() = nextCursor != null

    override suspend fun refresh(familyId: String): ApiResult<Unit> {
        refreshCalls += familyId
        refreshError?.let { error ->
            if ((error as? ApiError.Unexpected)?.status == 404) clear()
            return ApiResult.Failure(error)
        }
        val (items, cursor) = pages[null] ?: (emptyList<Moment>() to null)
        nextCursor = cursor
        _moments.value = items
        return ApiResult.Success(Unit)
    }

    override fun clear() {
        nextCursor = null
        _moments.value = emptyList()
        _myProfileId.value = null
    }

    override suspend fun restoreMoment(momentId: String, familyId: String): ApiResult<Unit> {
        val found = pages.values.flatMap { it.first }.firstOrNull { it.id == momentId }
            ?: return ApiResult.Failure(ApiError.Unexpected(404, null))
        _moments.update { current -> if (current.any { it.id == momentId }) current else current + found }
        return ApiResult.Success(Unit)
    }

    override suspend fun loadMore(): ApiResult<Unit> {
        val cursor = nextCursor ?: return ApiResult.Success(Unit)
        loadMoreCursors += cursor
        loadMoreError?.let { return ApiResult.Failure(it) }
        val (items, next) = pages[cursor] ?: (emptyList<Moment>() to null)
        nextCursor = next
        _moments.update { current ->
            val known = current.mapTo(HashSet()) { it.id }
            current + items.filterNot { it.id in known }
        }
        return ApiResult.Success(Unit)
    }

    override suspend fun setReaction(momentId: String, reaction: ReactionType?): ApiResult<Unit> {
        var found = false
        _moments.update { list ->
            list.map { moment ->
                if (moment.id != momentId) {
                    moment
                } else {
                    found = true
                    val counts = moment.reactions.counts.toMutableMap()
                    moment.reactions.myReaction?.let {
                        counts[it] = ((counts[it] ?: 0) - 1).coerceAtLeast(0)
                    }
                    reaction?.let { counts[it] = (counts[it] ?: 0) + 1 }
                    moment.copy(reactions = ReactionSummary(counts, reaction))
                }
            }
        }
        return if (found) {
            ApiResult.Success(Unit)
        } else {
            ApiResult.Failure(ApiError.Unexpected(404, null))
        }
    }

    override suspend fun updateMoment(momentId: String, edit: MomentEdit): ApiResult<Moment> {
        val updated = _moments.value.firstOrNull { it.id == momentId }?.let {
            it.copy(caption = edit.caption, place = if (edit.clearPlace) null else it.place)
        } ?: return ApiResult.Failure(ApiError.Unexpected(404, null))
        _moments.update { list -> list.map { if (it.id == momentId) updated else it } }
        return ApiResult.Success(updated)
    }

    override suspend fun deleteMoment(momentId: String): ApiResult<Unit> {
        deletedIds += momentId
        deleteError?.let { error ->
            if ((error as? ApiError.Unexpected)?.status == 404) {
                _moments.update { list -> list.filterNot { it.id == momentId } }
            }
            return ApiResult.Failure(error)
        }
        _moments.update { list -> list.filterNot { it.id == momentId } }
        return ApiResult.Success(Unit)
    }

    override suspend fun loadComments(momentId: String, cursor: String?): ApiResult<CommentPage> =
        ApiResult.Success(CommentPage(fakeComments[momentId].orEmpty().toList(), null))

    override suspend fun addComment(momentId: String, body: String, clientCommentId: String?): ApiResult<MomentComment> {
        val now = Instant.now()
        val comment = MomentComment(
            id = "fake-comment-${++fakeCommentCounter}",
            momentId = momentId,
            authorId = _myProfileId.value ?: "user-1",
            authorName = "You",
            text = body.trim(),
            createdAt = now,
            updatedAt = now,
        )
        fakeComments.getOrPut(momentId) { mutableListOf() }.add(comment)
        _moments.update { list ->
            list.map { if (it.id == momentId) it.copy(commentCount = it.commentCount + 1) else it }
        }
        return ApiResult.Success(comment)
    }

    override suspend fun editComment(commentId: String, body: String): ApiResult<MomentComment> {
        for (comments in fakeComments.values) {
            val index = comments.indexOfFirst { it.id == commentId }
            if (index >= 0) {
                val updated = comments[index].copy(text = body.trim(), updatedAt = Instant.now())
                comments[index] = updated
                return ApiResult.Success(updated)
            }
        }
        return ApiResult.Failure(ApiError.Unexpected(404, null))
    }

    override suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit> {
        val comments = fakeComments[momentId]
        val index = comments?.indexOfFirst { it.id == commentId } ?: -1
        if (index < 0) return ApiResult.Failure(ApiError.Unexpected(404, null))
        comments!!.removeAt(index)
        _moments.update { list ->
            list.map {
                if (it.id == momentId) it.copy(commentCount = (it.commentCount - 1).coerceAtLeast(0)) else it
            }
        }
        return ApiResult.Success(Unit)
    }

    companion object {
        fun sampleMoments(): List<Moment> = listOf(
            Moment(
                id = "preview-1",
                familyId = "family-1",
                authorId = "user-1",
                authorName = "Minh",
                caption = "Chiều hoàng hôn ở Hồ Xuân Hương",
                place = MomentPlace("Hồ Xuân Hương, Đà Lạt", 11.9404, 108.4583),
                mediaIds = listOf("media-1"),
                momentAt = Instant.parse("2026-12-02T09:00:00Z"),
                createdAt = Instant.parse("2026-12-02T09:00:00Z"),
                updatedAt = Instant.parse("2026-12-02T09:00:00Z"),
                reactions = ReactionSummary(mapOf(ReactionType.LIKE to 3), myReaction = ReactionType.LIKE),
                commentCount = 2,
            ),
        )
    }
}
