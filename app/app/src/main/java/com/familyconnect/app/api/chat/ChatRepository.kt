package com.familyconnect.app.api.chat

import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.CachedConversationEntity
import com.familyconnect.app.core.cache.CachedMessageEntity
import com.familyconnect.app.core.cache.SyncMetadataEntity
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.cache.isTransient
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

// Mirrors api/src/modules/chat/presentation/dto (OpenAPI tag "chat").
@Serializable
internal data class ConversationDto(val id: String, val familyId: String, val type: String, val createdAt: String)

/** POST /v1/families/:id/conversations/direct answers with the conversation and the other member. */
@Serializable
internal data class DirectConversationDto(
    val id: String,
    val familyId: String,
    val type: String,
    val createdAt: String,
    val peerUserId: String,
)

@Serializable
internal data class OpenDirectConversationRequest(val userId: String)

/** A location taken once on the sender's phone; stored as sent and never updated. */
@Serializable
internal data class LocationSnapshotDto(val lat: Double, val lon: Double, val accuracy: Double, val capturedAt: String)

@Serializable
internal data class MessageDto(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val type: String,
    val body: String?,
    val createdAt: String,
    /** The snapshot of a LOCATION message, or of a HELP message sent with one. */
    val location: LocationSnapshotDto? = null,
    /** Media ID of a PHOTO message; download it with GET /v1/media/{mediaId}. */
    val mediaId: String? = null,
)

@Serializable
internal data class MessagePageDto(val items: List<MessageDto>, val nextCursor: String?)

/** [type] and [location] are left out of the JSON when null, so a text message keeps its old shape. */
@Serializable
internal data class SendMessageRequest(
    val clientMessageId: String,
    val body: String? = null,
    val type: String? = null,
    val location: LocationSnapshotDto? = null,
    val mediaId: String? = null,
)

internal const val LOCATION = "LOCATION"
internal const val PHOTO = "PHOTO"

internal interface ChatRepository {
    suspend fun myUserId(): ApiResult<String>
    suspend fun groupConversation(familyId: String): ApiResult<ConversationDto>
    /**
     * Gets or creates the one direct conversation with [peerUserId] in the Family (F17). With [orCached], an
     * unreachable server gives the last known one, which may have been archived since.
     */
    suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean = false): ApiResult<DirectConversationDto>
    suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean = false): ApiResult<MessagePageDto>
    suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken? = null): ApiResult<MessageDto>
    suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto>
    /** Sends a PHOTO message that references media already uploaded to the Family (F18). */
    suspend fun sendPhoto(
        conversationId: String,
        clientMessageId: String,
        mediaId: String,
        session: AccessToken? = null,
    ): ApiResult<MessageDto>
    /** Sends a HELP message (F20): a request for help to the family, with an optional location snapshot. */
    suspend fun sendHelp(
        conversationId: String,
        clientMessageId: String,
        body: String,
        location: LocationSnapshotDto?,
        session: AccessToken? = null,
    ): ApiResult<MessageDto>
    /** Marks the caller's inbox notifications about the conversation read (F19). Idempotent. */
    suspend fun markRead(conversationId: String): ApiResult<Unit>
}

internal interface ChatService {
    @GET("v1/families/{id}/conversations/group")
    suspend fun groupConversation(@Path("id") familyId: String): Response<ConversationDto>

    @POST("v1/families/{id}/conversations/direct")
    suspend fun directConversation(
        @Path("id") familyId: String,
        @Body request: OpenDirectConversationRequest,
    ): Response<DirectConversationDto>

    @GET("v1/conversations/{id}/messages")
    suspend fun messages(
        @Path("id") conversationId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): Response<MessagePageDto>

    @POST("v1/conversations/{id}/messages")
    suspend fun send(@Path("id") conversationId: String, @Body request: SendMessageRequest, @Tag session: AccessToken?): Response<MessageDto>

    @POST("v1/conversations/{id}/read")
    suspend fun markRead(@Path("id") conversationId: String): Response<Unit>
}

internal class RetrofitChatRepository(
    private val service: ChatService,
    private val profile: ProfileService,
    private val json: Json,
    private val dao: CacheDao,
    private val policy: CachePolicy,
    private val purger: CachePurger,
) : ChatRepository {
    @Inject constructor(
        @AuthenticatedApi retrofit: Retrofit,
        profile: ProfileService,
        json: Json,
        dao: CacheDao,
        policy: CachePolicy,
        purger: CachePurger,
    ) : this(retrofit.create(ChatService::class.java), profile, json, dao, policy, purger)

    override suspend fun myUserId(): ApiResult<String> {
        dao.myUserId()?.let { return ApiResult.Success(it) }
        val epoch = policy.epoch()
        return when (val result = json.apiCall { profile.me() }) {
            is ApiResult.Success -> {
                policy.writeIfCurrent(epoch) { dao.saveMyUserId(result.value.id) }
                ApiResult.Success(result.value.id)
            }
            is ApiResult.Failure -> result
        }
    }

    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> {
        val key = CacheKeys.groupConversation(familyId)
        val cachedConversation = dao.conversation(familyId, GROUP)
        return policy.cacheFirst(
            metadata = cachedConversation?.let { dao.metadata(key) },
            ttlMs = CachePolicy.CONVERSATION_TTL_MS,
            cached = { requireNotNull(cachedConversation).toDto() },
            fetch = { json.apiCall { service.groupConversation(familyId) } },
            save = { dao.saveConversation(it.toEntity(), SyncMetadataEntity(key, familyId, policy.now())) },
            purge = { purger.purgeFamily(familyId) },
        )
    }

    // The server is always asked first: after a leave and rejoin it answers with a new, empty direct
    // conversation. The cached one is only for when the server cannot be reached.
    override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean): ApiResult<DirectConversationDto> {
        val epoch = policy.epoch()
        val result = json.apiCall { service.directConversation(familyId, OpenDirectConversationRequest(peerUserId)) }
        when {
            result is ApiResult.Success -> policy.writeIfCurrent(epoch) { dao.saveDirectConversation(result.value.toEntity()) }
            result.isNotFound -> dao.directConversation(familyId, peerUserId)?.let { forget(it) }
            orCached && result.isTransient ->
                dao.directConversation(familyId, peerUserId)?.let { return ApiResult.Success(it.toDirectDto(peerUserId)) }
        }
        return result
    }

    /** A refused direct conversation means the peer left, not that this Profile lost the Family. */
    private suspend fun forget(conversation: CachedConversationEntity) {
        if (conversation.peerUserId == null) purger.purgeFamily(conversation.familyId)
        else policy.writeIfCurrent(policy.epoch()) { dao.deleteConversation(conversation.id) }
    }

    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> {
        val conversation = dao.conversation(conversationId)
            ?: return json.apiCall { service.messages(conversationId, cursor, PAGE_SIZE) }
        val familyId = conversation.familyId
        val key = CacheKeys.messages(conversationId)
        val metadata = dao.metadata(key)
        if (cursor != null) return olderMessages(conversation, cursor)
        return policy.cacheFirst(
            metadata = metadata,
            ttlMs = CachePolicy.MESSAGES_TTL_MS,
            refresh = refresh || conversation.peerUserId != null,
            cached = { MessagePageDto(dao.messages(conversationId).map { it.toDto(json) }, dao.metadata(key)?.nextCursor) },
            fetch = { json.apiCall { service.messages(conversationId, null, PAGE_SIZE) } },
            save = save@{ page ->
                if (dao.conversation(conversationId) == null) return@save
                val cachedIds = dao.messages(conversationId).mapTo(HashSet()) { it.serverId }
                val merge = page.nextCursor != null && page.items.lastOrNull()?.id in cachedIds
                val nextCursor = if (merge) dao.metadata(key)?.nextCursor else page.nextCursor
                dao.saveMessages(
                    conversationId,
                    page.items.map { it.toEntity(familyId, json) },
                    replace = !merge,
                    SyncMetadataEntity(key, familyId, policy.now(), nextCursor),
                )
            },
            purge = { forget(conversation) },
        )
    }

    override suspend fun markRead(conversationId: String) = json.apiCall(empty = Unit) { service.markRead(conversationId) }

    private suspend fun olderMessages(conversation: CachedConversationEntity, cursor: String): ApiResult<MessagePageDto> {
        val conversationId = conversation.id
        val epoch = policy.epoch()
        val result = json.apiCall { service.messages(conversationId, cursor, PAGE_SIZE) }
        when {
            result is ApiResult.Success -> policy.writeIfCurrent(epoch) {
                val items = result.value.items.map { it.toEntity(conversation.familyId, json) }
                val metadata = dao.metadata(CacheKeys.messages(conversationId))
                if (metadata != null && metadata.nextCursor == cursor) {
                    dao.saveMessages(conversationId, items, replace = false, metadata.copy(nextCursor = result.value.nextCursor))
                }
            }
            result.isNotFound -> forget(conversation)
        }
        return result
    }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?) =
        post(conversationId, SendMessageRequest(clientMessageId, body), session)

    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto) =
        post(conversationId, SendMessageRequest(clientMessageId, type = LOCATION, location = location), session = null)

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ) = post(conversationId, SendMessageRequest(clientMessageId, type = PHOTO, mediaId = mediaId), session)

    override suspend fun sendHelp(
        conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?, session: AccessToken?,
    ) = post(conversationId, SendMessageRequest(clientMessageId, body, HELP, location = location), session)

    private suspend fun post(conversationId: String, request: SendMessageRequest, session: AccessToken?): ApiResult<MessageDto> {
        val result = json.apiCall { service.send(conversationId, request, session) }
        // A 404 can also be about the media (expired orphan, someone else's photo):
        // only a refused conversation means its data is gone.
        if (result.isNotFound && request.mediaId == null) {
            dao.conversation(conversationId)?.let { forget(it) }
        }
        return result
    }

    private companion object {
        const val GROUP = "GROUP"
        const val HELP = "HELP"
        const val PAGE_SIZE = 30
    }
}

private fun ConversationDto.toEntity() = CachedConversationEntity(id, familyId, type, createdAt)

private fun DirectConversationDto.toEntity() = CachedConversationEntity(id, familyId, type, createdAt, peerUserId)

private fun CachedConversationEntity.toDirectDto(peerUserId: String) =
    DirectConversationDto(id, familyId, type, createdAt, peerUserId)

private fun CachedConversationEntity.toDto() = ConversationDto(id, familyId, type, createdAt)

private fun MessageDto.toEntity(familyId: String, json: Json) = CachedMessageEntity(
    conversationId, clientMessageId, familyId, id, senderId, type, body, createdAt,
    location?.let { json.encodeToString(LocationSnapshotDto.serializer(), it) },
    mediaId,
)

private fun CachedMessageEntity.toDto(json: Json) = MessageDto(
    serverId, conversationId, senderId, clientMessageId, type, body, createdAt,
    locationJson?.let { json.decodeFromString(LocationSnapshotDto.serializer(), it) },
    mediaId,
)
