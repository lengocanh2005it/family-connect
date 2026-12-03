package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.moments.CommentBodyDto
import com.familyconnect.app.api.moments.CommentDto
import com.familyconnect.app.api.moments.MomentDto
import com.familyconnect.app.api.moments.MomentsService
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.model.CommentPage
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.model.ReactionType
import java.time.Instant
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@Singleton
internal class MomentsRepositoryImpl @Inject constructor(
    private val service: MomentsService,
    private val profiles: ProfileService,
    private val json: Json,
) : MomentsRepository {
    private val _moments = MutableStateFlow<List<Moment>>(emptyList())
    override val moments: StateFlow<List<Moment>> = _moments.asStateFlow()
    private val _myProfileId = MutableStateFlow<String?>(null)
    override val myProfileId: StateFlow<String?> = _myProfileId.asStateFlow()
    private val mutex = Mutex()
    private var generation = 0L
    private var familyId: String? = null
    private var nextCursor: String? = null

    override val hasMore: Boolean get() = nextCursor != null

    override fun clear() {
        generation++
        reset()
        _myProfileId.value = null
    }

    private suspend fun <T : Any> sessionCall(empty: T? = null, call: suspend () -> Response<T>): ApiResult<T> {
        val started = generation
        val result = json.apiCall(empty, call)
        if (started != generation) throw CancellationException("Moment session ended")
        return result
    }

    override suspend fun restoreMoment(momentId: String, familyId: String): ApiResult<Unit> = mutex.withLock {
        if (_moments.value.any { it.id == momentId }) return@withLock ApiResult.Success(Unit)
        var cursor: String? = null
        do {
            when (val result = sessionCall { service.list(familyId, cursor) }) {
                is ApiResult.Failure -> return@withLock result
                is ApiResult.Success -> {
                    val found = result.value.items.firstOrNull { it.id == momentId }
                    if (found != null) {
                        val profile = sessionCall { profiles.me() }
                        _myProfileId.value = (profile as? ApiResult.Success)?.value?.id
                        _moments.update { it + found.toMoment() }
                        return@withLock ApiResult.Success(Unit)
                    }
                    cursor = result.value.nextCursor
                }
            }
        } while (cursor != null)
        ApiResult.Failure(ApiError.Unexpected(404, null))
    }

    override suspend fun refresh(familyId: String): ApiResult<Unit> = mutex.withLock {
        val sameFamily = this.familyId == familyId
        val needsMe = !sameFamily || _myProfileId.value == null
        coroutineScope {
            val me = if (needsMe) async { sessionCall { profiles.me() } } else null
            val page = sessionCall { service.list(familyId) }
            when (val profile = me?.await()) {
                is ApiResult.Success -> _myProfileId.value = profile.value.id
                is ApiResult.Failure -> if (!sameFamily) _myProfileId.value = null
                null -> Unit
            }
            when (page) {
                is ApiResult.Failure -> {
                    if ((page.error as? ApiError.Unexpected)?.status == 404) clear()
                    else if (!sameFamily) reset()
                    page
                }
                is ApiResult.Success -> {
                    this@MomentsRepositoryImpl.familyId = familyId
                    nextCursor = page.value.nextCursor
                    _moments.value = page.value.items.map(MomentDto::toMoment)
                    ApiResult.Success(Unit)
                }
            }
        }
    }

    override suspend fun loadMore(): ApiResult<Unit> = mutex.withLock {
        val family = familyId ?: return@withLock ApiResult.Success(Unit)
        val cursor = nextCursor ?: return@withLock ApiResult.Success(Unit)
        when (val page = sessionCall { service.list(family, cursor) }) {
            is ApiResult.Failure -> page.also {
                if ((it.error as? ApiError.Unexpected)?.status == 404) clear()
            }
            is ApiResult.Success -> {
                nextCursor = page.value.nextCursor
                _moments.update { loaded ->
                    val known = loaded.mapTo(HashSet()) { it.id }
                    loaded + page.value.items.filterNot { it.id in known }.map(MomentDto::toMoment)
                }
                ApiResult.Success(Unit)
            }
        }
    }

    override fun toggleLike(momentId: String) = updateMoment(momentId) { moment ->
        val mine = moment.reactions.myReaction
        val counts = moment.reactions.counts.toMutableMap()
        if (mine == null) {
            counts[ReactionType.LIKE] = (counts[ReactionType.LIKE] ?: 0) + 1
            moment.copy(reactions = ReactionSummary(counts, ReactionType.LIKE))
        } else {
            counts[mine] = ((counts[mine] ?: 0) - 1).coerceAtLeast(0)
            moment.copy(reactions = ReactionSummary(counts, null))
        }
    }

    override suspend fun updateMoment(momentId: String, edit: MomentEdit): ApiResult<Moment> {
        val body = buildJsonObject {
            put("caption", edit.caption?.trim()?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull)
            if (edit.clearPlace) {
                put("placeName", JsonNull)
                put("lat", JsonNull)
                put("lon", JsonNull)
            }
        }
        return when (val result = sessionCall { service.update(momentId, body) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> {
                val updated = result.value.toMoment()
                var merged = updated
                updateMoment(momentId) { old -> updated.copy(reactions = old.reactions).also { merged = it } }
                ApiResult.Success(merged)
            }
        }
    }

    override suspend fun deleteMoment(momentId: String): ApiResult<Unit> =
        when (val result = sessionCall(empty = Unit) { service.delete(momentId) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> result.also { removeMoment(momentId) }
        }

    override suspend fun loadComments(momentId: String, cursor: String?): ApiResult<CommentPage> =
        when (val result = sessionCall { service.comments(momentId, cursor) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> ApiResult.Success(CommentPage(result.value.items.map(CommentDto::toComment), result.value.nextCursor))
        }

    override suspend fun addComment(momentId: String, body: String): ApiResult<MomentComment> =
        when (val result = sessionCall { service.addComment(momentId, CommentBodyDto(body.trim())) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> {
                updateMoment(momentId) { it.copy(commentCount = it.commentCount + 1) }
                ApiResult.Success(result.value.toComment())
            }
        }

    override suspend fun editComment(commentId: String, body: String): ApiResult<MomentComment> =
        when (val result = sessionCall { service.editComment(commentId, CommentBodyDto(body.trim())) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.value.toComment())
        }

    override suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit> =
        when (val result = sessionCall(empty = Unit) { service.deleteComment(commentId) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> result.also {
                updateMoment(momentId) { it.copy(commentCount = (it.commentCount - 1).coerceAtLeast(0)) }
            }
        }

    private fun reset() {
        familyId = null
        nextCursor = null
        _moments.value = emptyList()
    }

    private fun dropIfGone(momentId: String, error: ApiError) {
        if ((error as? ApiError.Unexpected)?.status == 404) removeMoment(momentId)
    }

    private fun removeMoment(momentId: String) {
        _moments.update { list -> list.filterNot { it.id == momentId } }
    }

    private fun updateMoment(momentId: String, change: (Moment) -> Moment) {
        _moments.update { list -> list.map { if (it.id == momentId) change(it) else it } }
    }
}

internal fun MomentDto.toMoment(): Moment {
    val place = when {
        placeName != null -> MomentPlace(placeName, lat, lon)
        lat != null && lon != null -> MomentPlace("Pinned place", lat, lon)
        else -> null
    }
    val counts = ReactionType.entries.associateWith { type ->
        reactionCounts.entries.firstOrNull { it.key.equals(type.name, ignoreCase = true) }?.value ?: 0
    }
    return Moment(
        id = id,
        familyId = familyId,
        authorId = authorId,
        authorName = author.displayName,
        caption = caption,
        place = place,
        mediaIds = media.sortedBy { it.sortOrder }.map { it.id },
        momentAt = Instant.parse(momentAt),
        createdAt = Instant.parse(createdAt),
        updatedAt = Instant.parse(updatedAt),
        reactions = ReactionSummary(counts),
        commentCount = commentCount,
    )
}

internal fun CommentDto.toComment() = MomentComment(
    id = id,
    momentId = momentId,
    authorId = authorId,
    authorName = author.displayName,
    text = body,
    createdAt = Instant.parse(createdAt),
    updatedAt = Instant.parse(updatedAt),
)
