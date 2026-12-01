package com.familyconnect.app.api.chat

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MediaResponse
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

    /** `POST /v1/families/{id}/media`: one JPEG, PNG or WebP of at most 10 MB (#32). */
    suspend fun uploadMedia(familyId: String, bytes: ByteArray, mimeType: String): ApiResult<MediaResponse>

    /** `GET /v1/media/{id}`: the photo bytes, for active family members only. */
    suspend fun media(mediaId: String): ApiResult<ByteArray>
}
