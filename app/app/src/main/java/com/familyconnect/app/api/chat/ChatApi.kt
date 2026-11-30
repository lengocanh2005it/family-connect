package com.familyconnect.app.api.chat

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.dto.OwnProfileResponse
import com.familyconnect.app.dto.SendMessageRequest

interface ChatApi {
    suspend fun me(): ApiResult<OwnProfileResponse>
    suspend fun families(): ApiResult<List<MyFamilyResponse>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberResponse>>
    suspend fun directConversations(familyId: String): ApiResult<List<DirectConversationResponse>>
    suspend fun openDirectConversation(familyId: String, userId: String): ApiResult<DirectConversationResponse>
    suspend fun groupConversation(familyId: String): ApiResult<ConversationResponse>
    suspend fun sendMessage(conversationId: String, request: SendMessageRequest): ApiResult<MessageResponse>
    suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?): ApiResult<MessagePageResponse>
    suspend fun messageChanges(conversationId: String, since: String?, limit: Int?): ApiResult<MessageChangesResponse>
}
