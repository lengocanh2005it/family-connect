package com.familyconnect.app.api.chat

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.OwnProfileResponse
import com.familyconnect.app.dto.SendMessageRequest

interface ChatApi {
    suspend fun me(): ApiResult<OwnProfileResponse>
    suspend fun groupConversation(familyId: String): ApiResult<ConversationResponse>
    suspend fun sendMessage(conversationId: String, request: SendMessageRequest): ApiResult<MessageResponse>
    suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?): ApiResult<MessagePageResponse>
}
