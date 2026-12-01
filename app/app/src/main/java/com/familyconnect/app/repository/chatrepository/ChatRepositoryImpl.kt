package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.dto.MessageType
import com.familyconnect.app.dto.SendMessageRequest
import com.familyconnect.app.model.ChatLocation
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A singleton, so the Messages tab and the chat threads share the member and group caches. */
@Singleton
class ChatRepositoryImpl @Inject constructor(private val api: ChatApi) : ChatRepository {
    /** Members by family id, from the last members call. */
    private val memberCache = ConcurrentHashMap<String, List<FamilyMemberResponse>>()

    /** Family id by group conversation id. A family's group chat never changes. */
    private val groupFamilies = ConcurrentHashMap<String, String>()

    /** Forgets every cached member list and group chat. Called on sign-out by [ChatSessionCleanup]. */
    fun clearCaches() {
        memberCache.clear()
        groupFamilies.clear()
    }

    override suspend fun myUserId() = api.me().map { it.id }

    override suspend fun families() = api.families()

    override suspend fun members(familyId: String) =
        api.members(familyId).also { if (it is ApiResult.Success) memberCache[familyId] = it.value }

    override suspend fun directConversations(familyId: String) = api.directConversations(familyId)

    override suspend fun openDirectConversation(familyId: String, userId: String) =
        api.openDirectConversation(familyId, userId).map { it.id }

    override suspend fun groupConversationId(familyId: String) =
        api.groupConversation(familyId).map { it.id }.also { if (it is ApiResult.Success) groupFamilies[it.value] = familyId }

    override suspend fun groupMemberNames(conversationId: String, refresh: Boolean): ApiResult<Map<String, String>?> {
        val familyId = groupFamilies[conversationId] ?: when (val found = findGroupFamily(conversationId)) {
            is ApiResult.Failure -> return found
            is ApiResult.Success -> found.value ?: return ApiResult.Success(null)
        }
        val members = memberCache[familyId]?.takeUnless { refresh } ?: when (val fetched = members(familyId)) {
            is ApiResult.Failure -> return fetched
            is ApiResult.Success -> fetched.value
        }
        return ApiResult.Success(members.associate { it.userId to it.displayName })
    }

    /** Asks for the group chat of each of the caller's families not seen yet, until one is [conversationId]. */
    private suspend fun findGroupFamily(conversationId: String): ApiResult<String?> {
        val families = when (val result = api.families()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        for (family in families) {
            if (groupFamilies.containsValue(family.id)) continue
            when (val group = groupConversationId(family.id)) {
                is ApiResult.Failure -> return group
                is ApiResult.Success -> if (group.value == conversationId) return ApiResult.Success(family.id)
            }
        }
        return ApiResult.Success(null)
    }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String) =
        // `type` omitted: the contract reads that as TEXT.
        api.sendMessage(conversationId, SendMessageRequest(clientMessageId, body = body))

    override suspend fun sendLocation(conversationId: String, clientMessageId: String, location: ChatLocation) =
        api.sendMessage(
            conversationId,
            SendMessageRequest(
                clientMessageId,
                type = MessageType.LOCATION,
                location = LocationSnapshotDto(location.lat, location.lon, location.accuracyMeters, location.capturedAt.toString()),
            ),
        )

    override suspend fun messages(conversationId: String, cursor: String?) =
        api.listMessages(conversationId, cursor, PAGE_SIZE)

    // No limit: the server default (100) per page.
    override suspend fun messageChanges(conversationId: String, since: String?) =
        api.messageChanges(conversationId, since, null)

    private fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
        is ApiResult.Success -> ApiResult.Success(transform(value))
        is ApiResult.Failure -> this
    }

    private companion object {
        const val PAGE_SIZE = 30
    }
}
