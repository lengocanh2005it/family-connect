package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.database.CacheDao
import com.familyconnect.app.core.database.CachedConversationEntity
import com.familyconnect.app.core.database.CachedFamilyEntity
import com.familyconnect.app.core.database.CachedFamilyMemberEntity
import com.familyconnect.app.core.database.CachedMessageEntity
import com.familyconnect.app.core.database.CachedProfileEntity
import com.familyconnect.app.core.database.SyncStreams
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MessageType
import com.familyconnect.app.dto.SendMessageRequest
import com.familyconnect.app.model.ChatLocation
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chat reads go to the network and are saved in the offline cache on the way through. When the
 * device is offline ([ApiError.Network]) a read answers from the cache if that source was fetched
 * before. A 404 means the caller lost access, so the cached copy is deleted (Section 8).
 */
@Singleton
class ChatRepositoryImpl @Inject constructor(
    private val api: ChatApi,
    private val cache: CacheDao,
    private val clock: Clock,
) : ChatRepository {
    /** Recently shown chat photos, least recently used first. Guarded by itself. Never written to disk. */
    private val photoCache = LinkedHashMap<String, ByteArray>(16, 0.75f, true)

    override suspend fun myUserId() = when (val result = api.me().map { it.id }) {
        is ApiResult.Success -> result.also { cache.saveProfile(CachedProfileEntity(userId = it.value)) }
        is ApiResult.Failure -> result.orCached { cache.myUserId() }
    }

    override suspend fun families() = when (val result = api.families()) {
        is ApiResult.Success -> result.also { families ->
            cache.replaceFamilies(families.value.mapIndexed { i, f -> CachedFamilyEntity(f.id, f.name, f.role, i) }, now())
        }
        is ApiResult.Failure -> result.orCached {
            cache.sync(SyncStreams.FAMILIES)?.let { cache.families().map { it.toDto() } }
        }
    }

    override suspend fun members(familyId: String) = when (val result = api.members(familyId)) {
        is ApiResult.Success -> result.also { members ->
            cache.replaceMembers(
                familyId,
                members.value.mapIndexed { i, m -> CachedFamilyMemberEntity(familyId, m.userId, m.displayName, m.role, i) },
                now(),
            )
        }
        is ApiResult.Failure -> {
            if (result.isNotFound) cache.forgetFamily(familyId)
            result.orCached { cachedMembers(familyId) }
        }
    }

    private suspend fun cachedMembers(familyId: String) =
        cache.sync(SyncStreams.members(familyId))?.let { cache.members(familyId).map { it.toDto() } }

    override suspend fun directConversations(familyId: String) = when (val result = api.directConversations(familyId)) {
        is ApiResult.Success -> result.also { directs ->
            cache.replaceDirects(
                familyId,
                directs.value.mapIndexed { i, d -> CachedConversationEntity(d.id, d.familyId, d.type, d.peerUserId, d.createdAt, i) },
                now(),
            )
        }
        is ApiResult.Failure -> result.orCached {
            cache.sync(SyncStreams.conversations(familyId))?.let { cache.directs(familyId).map { it.toDirect() } }
        }
    }

    override suspend fun openDirectConversation(familyId: String, userId: String) =
        api.openDirectConversation(familyId, userId).also { result ->
            if (result is ApiResult.Success) {
                val dm = result.value
                // Shown first until the next DM list refetch puts it in server order.
                cache.saveConversation(CachedConversationEntity(dm.id, dm.familyId, dm.type, dm.peerUserId, dm.createdAt, -1))
            }
        }.map { it.id }

    /** A family's group chat never changes, so a cached id is used without asking again. */
    override suspend fun groupConversationId(familyId: String): ApiResult<String> {
        cache.group(familyId)?.let { return ApiResult.Success(it.id) }
        return api.groupConversation(familyId).also { result ->
            if (result is ApiResult.Success) {
                val group = result.value
                cache.saveConversation(CachedConversationEntity(group.id, familyId, group.type, null, group.createdAt, 0))
            }
        }.map { it.id }
    }

    override suspend fun groupMemberNames(conversationId: String, refresh: Boolean): ApiResult<Map<String, String>?> {
        val familyId = when (val found = groupFamily(conversationId)) {
            is ApiResult.Failure -> return found
            is ApiResult.Success -> found.value ?: return ApiResult.Success(null)
        }
        val fetchedAt = cache.sync(SyncStreams.members(familyId))?.fetchedAtMillis
        val fresh = fetchedAt != null && now() - fetchedAt < MEMBERS_TTL_MS
        val members = cachedMembers(familyId)?.takeIf { fresh && !refresh } ?: when (val fetched = members(familyId)) {
            is ApiResult.Failure -> return fetched
            is ApiResult.Success -> fetched.value
        }
        return ApiResult.Success(members.associate { it.userId to it.displayName })
    }

    /** The family whose group chat is [conversationId], or null when it is not a group chat of the caller. */
    private suspend fun groupFamily(conversationId: String): ApiResult<String?> {
        cache.conversation(conversationId)?.let { return ApiResult.Success(if (it.peerUserId == null) it.familyId else null) }
        val families = when (val result = families()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        for (family in families) {
            if (cache.group(family.id) != null) continue
            when (val group = groupConversationId(family.id)) {
                is ApiResult.Failure -> return group
                is ApiResult.Success -> if (group.value == conversationId) return ApiResult.Success(family.id)
            }
        }
        return ApiResult.Success(null)
    }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String) =
        // `type` omitted: the contract reads that as TEXT.
        api.sendMessage(conversationId, SendMessageRequest(clientMessageId, body = body)).cached()

    override suspend fun sendLocation(conversationId: String, clientMessageId: String, location: ChatLocation) =
        api.sendMessage(
            conversationId,
            SendMessageRequest(
                clientMessageId,
                type = MessageType.LOCATION,
                location = LocationSnapshotDto(location.lat, location.lon, location.accuracyMeters, location.capturedAt.toString()),
            ),
        ).cached()

    override suspend fun uploadPhoto(conversationId: String, jpeg: ByteArray): ApiResult<String> {
        val familyId = when (val found = familyOf(conversationId)) {
            is ApiResult.Failure -> return found
            is ApiResult.Success -> found.value
        } ?: return ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        return api.uploadMedia(familyId, jpeg, JPEG).map { it.id }
    }

    override suspend fun sendPhoto(conversationId: String, clientMessageId: String, mediaId: String) =
        api.sendMessage(conversationId, SendMessageRequest(clientMessageId, type = MessageType.PHOTO, mediaId = mediaId)).cached()

    override suspend fun photo(mediaId: String): ApiResult<ByteArray> {
        synchronized(photoCache) { photoCache[mediaId] }?.let { return ApiResult.Success(it) }
        return api.media(mediaId).also { if (it is ApiResult.Success) cachePhoto(mediaId, it.value) }
    }

    /** Keeps at most [PHOTO_CACHE_BYTES] of photos, dropping the least recently used. */
    private fun cachePhoto(mediaId: String, bytes: ByteArray) = synchronized(photoCache) {
        photoCache[mediaId] = bytes
        var total = photoCache.values.sumOf { it.size }
        val oldest = photoCache.entries.iterator()
        while (total > PHOTO_CACHE_BYTES && oldest.hasNext()) {
            total -= oldest.next().value.size
            oldest.remove()
        }
    }

    /** The family of a group chat or DM of the caller, or null when it is neither. */
    private suspend fun familyOf(conversationId: String): ApiResult<String?> {
        cache.conversation(conversationId)?.let { return ApiResult.Success(it.familyId) }
        when (val group = groupFamily(conversationId)) {
            is ApiResult.Failure -> return group
            is ApiResult.Success -> group.value?.let { return group }
        }
        val families = when (val result = families()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        for (family in families) {
            when (val result = directConversations(family.id)) {
                is ApiResult.Failure -> return result
                is ApiResult.Success -> if (result.value.any { it.id == conversationId }) return ApiResult.Success(family.id)
            }
        }
        return ApiResult.Success(null)
    }

    override suspend fun messages(conversationId: String, cursor: String?) =
        api.listMessages(conversationId, cursor, PAGE_SIZE).also { result ->
            when {
                result is ApiResult.Success -> {
                    cache.saveMessages(result.value.items.map(CachedMessageEntity::from))
                    if (cursor == null) cache.touchSync(SyncStreams.messages(conversationId), now())
                }
                result is ApiResult.Failure && result.isNotFound -> cache.forgetConversation(conversationId)
            }
        }

    // No limit: the server default (100) per page.
    override suspend fun messageChanges(conversationId: String, since: String?) =
        api.messageChanges(conversationId, since, null).also { result ->
            if (result is ApiResult.Failure && result.isNotFound) cache.forgetConversation(conversationId)
        }

    override suspend fun cachedMessages(conversationId: String) = cache.messages(conversationId).map { it.toDto() }

    override suspend fun syncCursor(conversationId: String) = cache.sync(SyncStreams.messages(conversationId))?.cursor

    override suspend fun saveSyncPage(conversationId: String, changes: List<MessageResponse>, removed: Set<String>, cursor: String) =
        cache.applyMessageChanges(conversationId, changes.map(CachedMessageEntity::from), removed, cursor, now())

    override suspend fun dropSyncCursor(conversationId: String) = cache.deleteSync(SyncStreams.messages(conversationId))

    override suspend fun cacheSavedAt(conversationId: String) =
        cache.sync(SyncStreams.messages(conversationId))?.let { Instant.ofEpochMilli(it.fetchedAtMillis) }

    private suspend fun ApiResult<MessageResponse>.cached() = also {
        if (it is ApiResult.Success) cache.saveMessages(listOf(CachedMessageEntity.from(it.value)))
    }

    private fun now() = clock.millis()

    private val ApiResult.Failure.isNotFound get() = (error as? ApiError.Unexpected)?.status == 404

    /** Offline: the cached copy, when this source was cached before; otherwise the failure. */
    private suspend fun <T> ApiResult.Failure.orCached(cached: suspend () -> T?): ApiResult<T> =
        if (error == ApiError.Network) cached()?.let { ApiResult.Success(it) } ?: this else this

    private fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
        is ApiResult.Success -> ApiResult.Success(transform(value))
        is ApiResult.Failure -> this
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val JPEG = "image/jpeg"
        const val PHOTO_CACHE_BYTES = 16 * 1024 * 1024
        /** Group sender names are reused for this long before the member list is fetched again. */
        const val MEMBERS_TTL_MS = 10 * 60 * 1000L
    }
}
