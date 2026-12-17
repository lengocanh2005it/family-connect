package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.moments.CommentBodyDto
import com.familyconnect.app.api.moments.CommentDto
import com.familyconnect.app.api.moments.MomentDto
import com.familyconnect.app.api.moments.MomentsService
import com.familyconnect.app.api.moments.ReactionBodyDto
import com.familyconnect.app.api.moments.ReactionStateDto
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.CachedMomentEntity
import com.familyconnect.app.core.cache.SyncMetadataEntity
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.cache.isTransient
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Page size requested from the comments endpoint, sent explicitly instead of relying on the server default. */
private const val COMMENTS_PAGE_SIZE = 20

@Singleton
internal class MomentsRepositoryImpl @Inject constructor(
    private val service: MomentsService,
    private val profiles: ProfileService,
    private val json: Json,
    private val dao: CacheDao,
    private val policy: CachePolicy,
    private val purger: CachePurger,
) : MomentsRepository {
    private val _moments = MutableStateFlow<List<Moment>>(emptyList())
    override val moments: StateFlow<List<Moment>> = _moments.asStateFlow()
    private val _myProfileId = MutableStateFlow<String?>(null)
    override val myProfileId: StateFlow<String?> = _myProfileId.asStateFlow()
    private val mutex = Mutex()
    private val reactionInFlight = mutableSetOf<String>()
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
        val epoch = policy.epoch()
        var cursor: String? = null
        do {
            when (val result = sessionCall { service.list(familyId, cursor) }) {
                is ApiResult.Failure -> {
                    if (result.isNotFound) purger.purgeFamily(familyId, expectedEpoch = epoch)
                    return@withLock result
                }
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
        val key = CacheKeys.moments(familyId)
        val started = generation
        val epoch = policy.epoch()
        val metadata = if (sameFamily) null else dao.metadata(key)
        if (metadata != null) {
            val cachedFeed = dao.moments(familyId).map { it.toMoment() }
            ensureSession(started)
            this.familyId = familyId
            nextCursor = metadata.nextCursor
            _moments.value = cachedFeed
        }
        val needsMe = !sameFamily || _myProfileId.value == null
        coroutineScope {
            val me = if (needsMe) async { sessionCall { profiles.me() } } else null
            if (policy.isFresh(metadata, CachePolicy.MOMENTS_TTL_MS)) {
                me?.await()?.let { applyProfile(it, sameFamily, epoch, started) }
                return@coroutineScope ApiResult.Success(Unit)
            }
            val page = sessionCall { service.list(familyId) }
            me?.await()?.let { applyProfile(it, sameFamily, epoch, started) }
            ensureSession(started)
            when (page) {
                is ApiResult.Failure -> {
                    if (page.isNotFound) purger.purgeFamily(familyId, expectedEpoch = epoch) else if (!sameFamily && metadata == null) reset()
                    page
                }
                is ApiResult.Success -> {
                    this@MomentsRepositoryImpl.familyId = familyId
                    nextCursor = page.value.nextCursor
                    _moments.value = page.value.items.map(MomentDto::toMoment)
                    persistFeed(epoch, fetchedNow = true)
                    ApiResult.Success(Unit)
                }
            }
        }
    }

    override suspend fun loadMore(): ApiResult<Unit> = mutex.withLock {
        val family = familyId ?: return@withLock ApiResult.Success(Unit)
        val cursor = nextCursor ?: return@withLock ApiResult.Success(Unit)
        val epoch = policy.epoch()
        when (val page = sessionCall { service.list(family, cursor) }) {
            is ApiResult.Failure -> page.also { if (it.isNotFound) purger.purgeFamily(family, expectedEpoch = epoch) }
            is ApiResult.Success -> {
                nextCursor = page.value.nextCursor
                _moments.update { loaded ->
                    val known = loaded.mapTo(HashSet()) { it.id }
                    loaded + page.value.items.filterNot { it.id in known }.map(MomentDto::toMoment)
                }
                persistFeed(epoch)
                ApiResult.Success(Unit)
            }
        }
    }

    override suspend fun setReaction(momentId: String, reaction: ReactionType?): ApiResult<Unit> {
        val added = synchronized(reactionInFlight) { reactionInFlight.add(momentId) }
        if (!added) return ApiResult.Success(Unit)
        try {
            val moment = _moments.value.firstOrNull { it.id == momentId }
                ?: return ApiResult.Failure(ApiError.Unexpected(404, null))
            val snapshot = moment.reactions
            val epoch = policy.epoch()
            updateMoment(momentId) { it.copy(reactions = snapshot.withReaction(reaction)) }
            val result = if (reaction == null) {
                sessionCall { service.removeReaction(momentId) }
            } else {
                sessionCall { service.setReaction(momentId, ReactionBodyDto(reaction.name)) }
            }
            return when (result) {
                is ApiResult.Success -> {
                    result.value?.let { state ->
                        updateMoment(momentId) { it.copy(reactions = state.toSummary()) }
                    }
                    persistFeed(epoch)
                    ApiResult.Success(Unit)
                }
                is ApiResult.Failure -> {
                    if (result.isNotFound) {
                        dropIfGone(momentId, result.error)
                    } else {
                        updateMoment(momentId) { it.copy(reactions = snapshot) }
                    }
                    result
                }
            }
        } finally {
            synchronized(reactionInFlight) { reactionInFlight.remove(momentId) }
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
        val epoch = policy.epoch()
        return when (val result = sessionCall { service.update(momentId, body) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> {
                val updated = result.value.toMoment()
                var merged = updated
                updateMoment(momentId) { old -> updated.copy(reactions = old.reactions).also { merged = it } }
                persistFeed(epoch)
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
        when (val result = sessionCall { service.comments(momentId, cursor, COMMENTS_PAGE_SIZE) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> ApiResult.Success(CommentPage(result.value.items.map(CommentDto::toComment), result.value.nextCursor))
        }

    override suspend fun addComment(momentId: String, body: String, clientCommentId: String?): ApiResult<MomentComment> {
        val epoch = policy.epoch()
        return when (val result = sessionCall { service.addComment(momentId, CommentBodyDto(body.trim(), clientCommentId)) }) {
            is ApiResult.Failure -> result.also { dropIfGone(momentId, it.error) }
            is ApiResult.Success -> {
                updateMoment(momentId) { it.copy(commentCount = it.commentCount + 1) }
                persistFeed(epoch)
                ApiResult.Success(result.value.toComment())
            }
        }
    }

    override suspend fun editComment(commentId: String, body: String): ApiResult<MomentComment> =
        when (val result = sessionCall { service.editComment(commentId, CommentBodyDto(body.trim())) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.value.toComment())
        }

    override suspend fun deleteComment(momentId: String, commentId: String): ApiResult<Unit> {
        val epoch = policy.epoch()
        return when (val result = sessionCall(empty = Unit) { service.deleteComment(commentId) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> result.also {
                updateMoment(momentId) { it.copy(commentCount = (it.commentCount - 1).coerceAtLeast(0)) }
                persistFeed(epoch)
            }
        }
    }

    private fun reset() {
        familyId = null
        nextCursor = null
        _moments.value = emptyList()
    }

    private suspend fun dropIfGone(momentId: String, error: ApiError) {
        if ((error as? ApiError.Unexpected)?.status == 404) removeMoment(momentId)
    }

    private suspend fun removeMoment(momentId: String) {
        _moments.update { list -> list.filterNot { it.id == momentId } }
        dao.deleteMoment(momentId)
    }

    private suspend fun persistFeed(epoch: Long, fetchedNow: Boolean = false) {
        val family = familyId ?: return
        val key = CacheKeys.moments(family)
        policy.writeIfCurrent(epoch) {
            val fetchedAt = if (fetchedNow) policy.now() else dao.metadata(key)?.lastFetchedAtEpochMs ?: return@writeIfCurrent
            dao.replaceMoments(
                family,
                _moments.value.filter { it.familyId == family }.mapIndexed { index, moment -> moment.toEntity(index) },
                SyncMetadataEntity(key, family, fetchedAt, nextCursor),
            )
        }
    }

    private suspend fun applyProfile(profile: ApiResult<OwnProfileDto>, sameFamily: Boolean, epoch: Long, started: Long) {
        val id = when (profile) {
            is ApiResult.Success -> profile.value.id.also { id -> policy.writeIfCurrent(epoch) { dao.saveMyUserId(id) } }
            is ApiResult.Failure -> if (profile.isTransient) dao.myUserId() else null
        }
        ensureSession(started)
        if (id != null) _myProfileId.value = id else if (!sameFamily) _myProfileId.value = null
    }

    private fun ensureSession(started: Long) {
        if (started != generation) throw CancellationException("Moment session ended")
    }

    private fun Moment.toEntity(sortOrder: Int) = CachedMomentEntity(
        id = id,
        familyId = familyId,
        sortOrder = sortOrder,
        authorId = authorId,
        authorName = authorName,
        caption = caption,
        placeName = place?.label,
        lat = place?.lat,
        lon = place?.lon,
        mediaIdsJson = json.encodeToString(mediaIds),
        momentAtEpochMs = momentAt.toEpochMilli(),
        createdAtEpochMs = createdAt.toEpochMilli(),
        updatedAtEpochMs = updatedAt.toEpochMilli(),
        reactionCountsJson = json.encodeToString(reactions.counts.mapKeys { it.key.name }),
        myReaction = reactions.myReaction?.name,
        commentCount = commentCount,
    )

    private fun CachedMomentEntity.toMoment(): Moment {
        val counts = json.decodeFromString<Map<String, Int>>(reactionCountsJson)
        return Moment(
            id = id,
            familyId = familyId,
            authorId = authorId,
            authorName = authorName,
            caption = caption,
            place = placeName?.let { MomentPlace(it, lat, lon) },
            mediaIds = json.decodeFromString(mediaIdsJson),
            momentAt = Instant.ofEpochMilli(momentAtEpochMs),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            updatedAt = Instant.ofEpochMilli(updatedAtEpochMs),
            reactions = ReactionSummary(
                ReactionType.entries.associateWith { counts[it.name] ?: 0 },
                myReaction?.let(ReactionType::valueOf),
            ),
            commentCount = commentCount,
        )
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
    val counts = reactionCounts.toReactionCounts()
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
        reactions = ReactionSummary(
            counts,
            myReaction?.let { name ->
                ReactionType.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            },
        ),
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

private fun Map<String, Int>.toReactionCounts(): Map<ReactionType, Int> =
    ReactionType.entries.associateWith { type ->
        entries.firstOrNull { it.key.equals(type.name, ignoreCase = true) }?.value ?: 0
    }

private fun ReactionStateDto.toSummary(): ReactionSummary = ReactionSummary(
    reactionCounts.toReactionCounts(),
    myReaction?.let { name ->
        ReactionType.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    },
)

private fun ReactionSummary.withReaction(reaction: ReactionType?): ReactionSummary {
    if (myReaction == reaction) return this
    val counts = counts.toMutableMap()
    myReaction?.let { counts[it] = ((counts[it] ?: 0) - 1).coerceAtLeast(0) }
    reaction?.let { counts[it] = (counts[it] ?: 0) + 1 }
    return ReactionSummary(counts, reaction)
}
