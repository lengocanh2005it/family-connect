package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse

interface ChatRepository {
    suspend fun myUserId(): ApiResult<String>
    suspend fun groupConversationId(familyId: String): ApiResult<String>
    suspend fun send(conversationId: String, clientMessageId: String, body: String): ApiResult<MessageResponse>

    /** One page, newest first. Pass the previous page's `nextCursor` for older messages. */
    suspend fun messages(conversationId: String, cursor: String?): ApiResult<MessagePageResponse>
}
