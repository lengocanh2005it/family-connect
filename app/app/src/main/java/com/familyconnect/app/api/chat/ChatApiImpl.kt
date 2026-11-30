package com.familyconnect.app.api.chat

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MediaResponse
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.dto.OpenDirectConversationRequest
import com.familyconnect.app.dto.OwnProfileResponse
import com.familyconnect.app.dto.SendMessageRequest
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

internal interface ChatService {
    @GET("v1/me")
    suspend fun me(): Response<OwnProfileResponse>

    @GET("v1/families")
    suspend fun families(): Response<List<MyFamilyResponse>>

    @GET("v1/families/{id}/members")
    suspend fun members(@Path("id") familyId: String): Response<List<FamilyMemberResponse>>

    @GET("v1/families/{id}/conversations/direct")
    suspend fun directConversations(@Path("id") familyId: String): Response<List<DirectConversationResponse>>

    @POST("v1/families/{id}/conversations/direct")
    suspend fun openDirectConversation(
        @Path("id") familyId: String,
        @Body body: OpenDirectConversationRequest,
    ): Response<DirectConversationResponse>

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

    @GET("v1/conversations/{id}/messages/changes")
    suspend fun messageChanges(
        @Path("id") conversationId: String,
        @Query("since") since: String?,
        @Query("limit") limit: Int?,
    ): Response<MessageChangesResponse>

    @Multipart
    @POST("v1/families/{id}/media")
    suspend fun uploadMedia(@Path("id") familyId: String, @Part file: MultipartBody.Part): Response<MediaResponse>

    @GET("v1/media/{id}")
    suspend fun media(@Path("id") mediaId: String): Response<ResponseBody>
}

class ChatApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : ChatApi {
    private val service = retrofit.create(ChatService::class.java)

    override suspend fun me() = json.apiCall { service.me() }

    override suspend fun families() = json.apiCall { service.families() }

    override suspend fun members(familyId: String) = json.apiCall { service.members(familyId) }

    override suspend fun directConversations(familyId: String) = json.apiCall { service.directConversations(familyId) }

    override suspend fun openDirectConversation(familyId: String, userId: String) =
        json.apiCall { service.openDirectConversation(familyId, OpenDirectConversationRequest(userId)) }

    override suspend fun groupConversation(familyId: String) = json.apiCall { service.groupConversation(familyId) }

    override suspend fun sendMessage(conversationId: String, request: SendMessageRequest) =
        json.apiCall { service.sendMessage(conversationId, request) }

    override suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?) =
        json.apiCall { service.listMessages(conversationId, cursor, limit) }

    override suspend fun messageChanges(conversationId: String, since: String?, limit: Int?) =
        json.apiCall { service.messageChanges(conversationId, since, limit) }

    override suspend fun uploadMedia(familyId: String, bytes: ByteArray, mimeType: String): ApiResult<MediaResponse> {
        // The server detects the type from the bytes; the name and part type are informational.
        val part = MultipartBody.Part.createFormData("file", "photo.jpg", bytes.toRequestBody(mimeType.toMediaType()))
        return json.apiCall { service.uploadMedia(familyId, part) }
    }

    override suspend fun media(mediaId: String): ApiResult<ByteArray> =
        when (val result = json.apiCall { service.media(mediaId) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> withContext(Dispatchers.IO) {
                try {
                    ApiResult.Success(result.value.use { it.bytes() })
                } catch (_: IOException) {
                    ApiResult.Failure(ApiError.Network)
                }
            }
        }
}
