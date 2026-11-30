package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.repository.chatrepository.ChatRepository

internal const val ME = "user-me"
internal const val CONVERSATION = "conversation-1"

internal fun message(id: String, createdAt: String, senderId: String = "user-other", clientMessageId: String = "client-$id", body: String = "body $id") =
    MessageResponse(id, CONVERSATION, senderId, clientMessageId, "TEXT", body, createdAt)

internal class FakeChatRepository : ChatRepository {
    data class Sent(val conversationId: String, val clientMessageId: String, val body: String)

    val sent = mutableListOf<Sent>()
    val cursors = mutableListOf<String?>()
    var me: ApiResult<String> = ApiResult.Success(ME)
    var pages: MutableMap<String?, suspend () -> ApiResult<MessagePageResponse>> =
        mutableMapOf(null to { ApiResult.Success(MessagePageResponse(emptyList(), null)) })
    var sendResult: suspend (Sent) -> ApiResult<MessageResponse> = { request ->
        ApiResult.Success(message("server-${request.clientMessageId}", "2026-12-01T10:00:00Z", ME, request.clientMessageId, request.body))
    }

    override suspend fun myUserId() = me

    override suspend fun groupConversationId(familyId: String): ApiResult<String> = ApiResult.Success(CONVERSATION)

    override suspend fun send(conversationId: String, clientMessageId: String, body: String): ApiResult<MessageResponse> {
        val request = Sent(conversationId, clientMessageId, body)
        sent += request
        return sendResult(request)
    }

    override suspend fun messages(conversationId: String, cursor: String?): ApiResult<MessagePageResponse> {
        cursors += cursor
        return pages.getValue(cursor)()
    }
}
