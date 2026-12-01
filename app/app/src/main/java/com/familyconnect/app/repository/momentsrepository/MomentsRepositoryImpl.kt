package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.core.database.CacheDao
import com.familyconnect.app.core.database.CachedCommentEntity
import com.familyconnect.app.core.database.CachedMomentEntity
import com.familyconnect.app.core.database.SyncStreams
import com.familyconnect.app.core.network.ApiError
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
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.familyContext
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.serialization.json.Json

/** Profile, family, member and media calls reuse the chat client and its caches. */
class MomentsRepositoryImpl @Inject constructor(
    private val api: MomentsApi,
    private val chatApi: ChatApi,
    private val chat: ChatRepository,
    private val cache: CacheDao,
    private val json: Json,
    private val clock: Clock,
) : MomentsRepository {
    override suspend fun context(familyId: String?) = chat.familyContext(familyId)

    override suspend fun cachedFeed(familyId: String): SavedFeed? {
        val sync = cache.sync(SyncStreams.moments(familyId)) ?: return null
        val page = MomentFeedPage(cache.feed(familyId).map { decode(it.json) }, sync.cursor)
        return SavedFeed(page, Instant.ofEpochMilli(sync.fetchedAtMillis))
    }

    override suspend fun cachedMoment(momentId: String): SavedMoment? {
        val moment = cache.moment(momentId)?.let { decode(it.json) } ?: return null
        val sync = cache.sync(SyncStreams.comments(momentId))
        val comments = CommentPage(cache.comments(momentId).map { it.toDto() }, sync?.cursor)
        return SavedMoment(moment, comments, sync?.let { Instant.ofEpochMilli(it.fetchedAtMillis) })
    }

    override suspend fun feed(familyId: String, cursor: String?) = api.feed(familyId, cursor, PAGE_SIZE).also { result ->
        when {
            result is ApiResult.Success -> {
                val rows = result.value.items.map { CachedMomentEntity(it.id, familyId, 0, encode(it)) }
                if (cursor == null) cache.replaceFeed(familyId, rows, result.value.nextCursor, now())
                else cache.appendFeed(familyId, rows, result.value.nextCursor, now())
            }
            result.isNotFound -> cache.forgetMoments(familyId)
        }
    }

    override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray): ApiResult<String> =
        when (val result = chatApi.uploadMedia(familyId, jpeg, "image/jpeg")) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.value.id)
        }

    override suspend fun create(familyId: String, request: CreateMomentRequest) = api.createMoment(familyId, request)

    override suspend fun moment(momentId: String) = api.moment(momentId).also { result ->
        if (result is ApiResult.Success) cache.saveMoment(momentId, result.value.familyId, encode(result.value))
        if (result.isNotFound) cache.forgetMoment(momentId)
    }

    override suspend fun editMoment(momentId: String, request: UpdateMomentRequest) = api.editMoment(momentId, request).also { result ->
        if (result is ApiResult.Success) cache.saveMoment(momentId, result.value.familyId, encode(result.value))
        if (result.isNotFound) cache.forgetMoment(momentId)
    }

    override suspend fun deleteMoment(momentId: String) = api.deleteMoment(momentId).also { result ->
        if (result is ApiResult.Success || result.isNotFound) cache.forgetMoment(momentId)
    }

    override suspend fun comments(momentId: String, cursor: String?) = api.comments(momentId, cursor, PAGE_SIZE).also { result ->
        when {
            result is ApiResult.Success -> {
                val rows = result.value.items.map(CachedCommentEntity::from)
                if (cursor == null) cache.replaceComments(momentId, rows, result.value.nextCursor, now())
                else cache.appendComments(momentId, rows, result.value.nextCursor, now())
            }
            result.isNotFound -> cache.forgetMoment(momentId)
        }
    }

    override suspend fun addComment(momentId: String, requestId: String, body: String) =
        api.addComment(momentId, CreateCommentRequest(requestId, body)).savedComment(momentId)

    override suspend fun editComment(momentId: String, commentId: String, body: String) =
        api.editComment(momentId, commentId, UpdateCommentRequest(body)).savedComment(momentId)

    override suspend fun deleteComment(momentId: String, commentId: String) = api.deleteComment(momentId, commentId).also { result ->
        if (result is ApiResult.Success || result.isNotFound) cache.deleteComment(commentId)
    }

    override suspend fun setReaction(momentId: String, type: ReactionType) = api.setReaction(momentId, type).savedReactions(momentId)

    override suspend fun removeReaction(momentId: String) = api.removeReaction(momentId).savedReactions(momentId)

    override suspend fun photo(mediaId: String) = chat.photo(mediaId)

    private suspend fun ApiResult<CommentResponse>.savedComment(momentId: String) = also { result ->
        if (result is ApiResult.Success) cache.saveComments(listOf(CachedCommentEntity.from(result.value)))
        if (result.isNotFound) cache.forgetMoment(momentId)
    }

    private suspend fun ApiResult<ReactionSummary>.savedReactions(momentId: String) = also { result ->
        if (result is ApiResult.Success) {
            val cached = cache.moment(momentId) ?: return@also
            cache.updateMomentJson(momentId, encode(decode(cached.json).copy(reactions = result.value)))
        }
        if (result.isNotFound) cache.forgetMoment(momentId)
    }

    private fun encode(moment: MomentResponse) = json.encodeToString(MomentResponse.serializer(), moment)

    private fun decode(text: String) = json.decodeFromString(MomentResponse.serializer(), text)

    private fun now() = clock.millis()

    private val ApiResult<*>.isNotFound get() = this is ApiResult.Failure && (error as? ApiError.Unexpected)?.status == 404

    private companion object {
        const val PAGE_SIZE = 20
    }
}
