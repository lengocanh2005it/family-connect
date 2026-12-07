package com.familyconnect.app.api.chat

import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.network.ApiResult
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

// Mirrors api/src/modules/chat/presentation/dto (OpenAPI tag "chat").
@Serializable
internal data class ConversationDto(val id: String, val familyId: String, val type: String, val createdAt: String)

@Serializable
internal data class MessageDto(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val type: String,
    val body: String?,
    val createdAt: String,
)

@Serializable
internal data class MessagePageDto(val items: List<MessageDto>, val nextCursor: String?)

@Serializable
internal data class SendMessageRequest(val clientMessageId: String, val body: String)

internal interface ChatRepository {
    suspend fun myUserId(): ApiResult<String>
    suspend fun groupConversation(familyId: String): ApiResult<ConversationDto>
    suspend fun messages(conversationId: String, cursor: String?): ApiResult<MessagePageDto>
    suspend fun send(conversationId: String, clientMessageId: String, body: String): ApiResult<MessageDto>
}

internal interface ChatService {
    @GET("v1/families/{id}/conversations/group")
    suspend fun groupConversation(@Path("id") familyId: String): Response<ConversationDto>

    @GET("v1/conversations/{id}/messages")
    suspend fun messages(
        @Path("id") conversationId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): Response<MessagePageDto>

    @POST("v1/conversations/{id}/messages")
    suspend fun send(@Path("id") conversationId: String, @Body request: SendMessageRequest): Response<MessageDto>
}

internal class RetrofitChatRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val profile: ProfileService,
    private val json: Json,
) : ChatRepository {
    private val service = retrofit.create(ChatService::class.java)

    override suspend fun myUserId(): ApiResult<String> = when (val result = json.apiCall { profile.me() }) {
        is ApiResult.Success -> ApiResult.Success(result.value.id)
        is ApiResult.Failure -> result
    }

    override suspend fun groupConversation(familyId: String) = json.apiCall { service.groupConversation(familyId) }

    override suspend fun messages(conversationId: String, cursor: String?) =
        json.apiCall { service.messages(conversationId, cursor, PAGE_SIZE) }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String) =
        json.apiCall { service.send(conversationId, SendMessageRequest(clientMessageId, body)) }

    private companion object {
        const val PAGE_SIZE = 30
    }
}
