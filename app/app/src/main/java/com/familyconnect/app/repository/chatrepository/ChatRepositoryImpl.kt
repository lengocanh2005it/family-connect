package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.SendMessageRequest
import javax.inject.Inject

class ChatRepositoryImpl @Inject constructor(private val api: ChatApi) : ChatRepository {
    override suspend fun myUserId() = api.me().map { it.id }

    override suspend fun families() = api.families()

    override suspend fun members(familyId: String) = api.members(familyId)

    override suspend fun directConversations(familyId: String) = api.directConversations(familyId)

    override suspend fun openDirectConversation(familyId: String, userId: String) =
        api.openDirectConversation(familyId, userId).map { it.id }

    override suspend fun groupConversationId(familyId: String) = api.groupConversation(familyId).map { it.id }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String) =
        api.sendMessage(conversationId, SendMessageRequest(clientMessageId, body))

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
