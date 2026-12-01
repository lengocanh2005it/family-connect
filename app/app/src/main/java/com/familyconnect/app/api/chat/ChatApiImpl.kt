package com.familyconnect.app.api.chat

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.OwnProfileResponse
import com.familyconnect.app.dto.SendMessageRequest
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

internal interface ChatService {
    @GET("v1/me")
    suspend fun me(): Response<OwnProfileResponse>

    @GET("v1/families/{id}/conversations/group")
    suspend fun groupConversation(@Path("id") familyId: String): Response<ConversationResponse>

    @POST("v1/conversations/{id}/messages")
    suspend fun sendMessage(@Path("id") conversationId: String, @Body body: SendMessageRequest): Response<MessageResponse>

    @GET("v1/conversations/{id}/messages")
    suspend fun listMessages(
        @Path("id") conversationId: String,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int?,
    ): Response<MessagePageResponse>
}

class ChatApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : ChatApi {
    private val service = retrofit.create(ChatService::class.java)

    override suspend fun me() = json.apiCall { service.me() }

    override suspend fun groupConversation(familyId: String) = json.apiCall { service.groupConversation(familyId) }

    override suspend fun sendMessage(conversationId: String, request: SendMessageRequest) =
        json.apiCall { service.sendMessage(conversationId, request) }

    override suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?) =
        json.apiCall { service.listMessages(conversationId, cursor, limit) }
}
