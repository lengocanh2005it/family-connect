package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.repository.chatrepository.ChatRepository

internal const val ME = "user-me"
internal const val CONVERSATION = "conversation-1"

internal fun message(
    id: String,
    createdAt: String,
    senderId: String = "user-other",
    clientMessageId: String = "client-$id",
    body: String? = "body $id",
    type: String = "TEXT",
    location: LocationSnapshotDto? = null,
    mediaId: String? = null,
) = MessageResponse(id, CONVERSATION, senderId, clientMessageId, type, body, createdAt, location, mediaId)

internal class FakeChatRepository : ChatRepository {
    /** One send call: [body] for text, [location] for a location message, [mediaId] for a photo. */
    data class Sent(
        val conversationId: String,
        val clientMessageId: String,
        val body: String?,
        val location: ChatLocation? = null,
        val mediaId: String? = null,
    )

    val sent = mutableListOf<Sent>()
    val cursors = mutableListOf<String?>()
    var me: ApiResult<String> = ApiResult.Success(ME)
    var pages: MutableMap<String?, suspend () -> ApiResult<MessagePageResponse>> =
        mutableMapOf(null to { ApiResult.Success(MessagePageResponse(emptyList(), null)) })
    var sendResult: suspend (Sent) -> ApiResult<MessageResponse> = { request ->
        val location = request.location?.let { LocationSnapshotDto(it.lat, it.lon, it.accuracyMeters, it.capturedAt.toString()) }
        ApiResult.Success(
            message(
                "server-${request.clientMessageId}", "2026-12-01T10:00:00Z", ME, request.clientMessageId, request.body,
                type = when {
                    location != null -> "LOCATION"
                    request.mediaId != null -> "PHOTO"
                    else -> "TEXT"
                },
                location = location, mediaId = request.mediaId,
            ),
        )
    }

    override suspend fun myUserId() = me

    var familyList: ApiResult<List<MyFamilyResponse>> = ApiResult.Success(emptyList())
    var memberList: (String) -> ApiResult<List<FamilyMemberResponse>> = { ApiResult.Success(emptyList()) }
    var directList: (String) -> ApiResult<List<DirectConversationResponse>> = { ApiResult.Success(emptyList()) }
    var openDirect: suspend (familyId: String, userId: String) -> ApiResult<String> = { _, userId -> ApiResult.Success("dm-$userId") }
    val opened = mutableListOf<Pair<String, String>>()

    override suspend fun families() = familyList

    override suspend fun members(familyId: String) = memberList(familyId)

    override suspend fun groupConversationId(familyId: String): ApiResult<String> = ApiResult.Success("group-$familyId")

    /** Names returned by [groupMemberNames] for its `refresh` flag; null (a DM) by default. */
    var groupNames: (refresh: Boolean) -> ApiResult<Map<String, String>?> = { ApiResult.Success(null) }

    /** The `refresh` flag of every groupMemberNames call, in order. */
    val nameLoads = mutableListOf<Boolean>()

    override suspend fun groupMemberNames(conversationId: String, refresh: Boolean): ApiResult<Map<String, String>?> {
        nameLoads += refresh
        return groupNames(refresh)
    }

    override suspend fun directConversations(familyId: String) = directList(familyId)

    override suspend fun openDirectConversation(familyId: String, userId: String): ApiResult<String> {
        opened += familyId to userId
        return openDirect(familyId, userId)
    }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String): ApiResult<MessageResponse> {
        val request = Sent(conversationId, clientMessageId, body)
        sent += request
        return sendResult(request).also { if (it is ApiResult.Success) cachedById[it.value.id] = it.value }
    }

    override suspend fun sendLocation(conversationId: String, clientMessageId: String, location: ChatLocation): ApiResult<MessageResponse> {
        val request = Sent(conversationId, clientMessageId, null, location)
        sent += request
        return sendResult(request).also { if (it is ApiResult.Success) cachedById[it.value.id] = it.value }
    }

    /** The JPEG of every upload call, in order. */
    val uploads = mutableListOf<ByteArray>()
    var uploadResult: suspend (Int) -> ApiResult<String> = { n -> ApiResult.Success("media-$n") }

    override suspend fun uploadPhoto(conversationId: String, jpeg: ByteArray): ApiResult<String> {
        uploads += jpeg
        return uploadResult(uploads.size)
    }

    override suspend fun sendPhoto(conversationId: String, clientMessageId: String, mediaId: String): ApiResult<MessageResponse> {
        val request = Sent(conversationId, clientMessageId, null, mediaId = mediaId)
        sent += request
        return sendResult(request).also { if (it is ApiResult.Success) cachedById[it.value.id] = it.value }
    }

    /** The media id of every photo fetch, in order. */
    val photoFetches = mutableListOf<String>()
    var photoResult: suspend (String) -> ApiResult<ByteArray> = { ApiResult.Success(byteArrayOf(1, 2, 3)) }

    override suspend fun photo(mediaId: String): ApiResult<ByteArray> {
        photoFetches += mediaId
        return photoResult(mediaId)
    }

    override suspend fun messages(conversationId: String, cursor: String?): ApiResult<MessagePageResponse> {
        cursors += cursor
        return pages.getValue(cursor)()
    }

    /** The `since` of every messageChanges call, in order. */
    val sinces = mutableListOf<String?>()
    var changes: MutableMap<String?, suspend () -> ApiResult<MessageChangesResponse>> = mutableMapOf()

    override suspend fun messageChanges(conversationId: String, since: String?): ApiResult<MessageChangesResponse> {
        sinces += since
        return changes.getValue(since)()
    }

    /** The offline cache: stored messages by server id, and the sync cursor (null before the first catch-up). */
    val cachedById = LinkedHashMap<String, MessageResponse>()
    var savedCursor: String? = null

    override suspend fun cachedMessages(conversationId: String) = cachedById.values.sortedWith(compareBy({ it.createdAt }, { it.id }))

    override suspend fun syncCursor(conversationId: String) = savedCursor

    override suspend fun saveSyncPage(conversationId: String, changes: List<MessageResponse>, removed: Set<String>, cursor: String) {
        changes.forEach { cachedById[it.id] = it }
        cachedById.keys.removeAll(removed)
        savedCursor = cursor
    }

    override suspend fun dropSyncCursor(conversationId: String) { savedCursor = null }

    var savedAt: java.time.Instant? = null

    override suspend fun cacheSavedAt(conversationId: String) = savedAt
}
