package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.CreateCommentRequest
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.dto.SetReactionRequest
import com.familyconnect.app.dto.UpdateCommentRequest
import com.familyconnect.app.dto.UpdateMomentRequest
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

internal interface MomentsService {
    @POST("v1/families/{id}/moments")
    suspend fun createMoment(@Path("id") familyId: String, @Body body: CreateMomentRequest): Response<MomentResponse>

    @GET("v1/families/{id}/moments")
    suspend fun feed(@Path("id") familyId: String, @Query("cursor") cursor: String?, @Query("limit") limit: Int?): Response<MomentFeedPage>

    @GET("v1/moments/{id}")
    suspend fun moment(@Path("id") momentId: String): Response<MomentResponse>

    @PATCH("v1/moments/{id}")
    suspend fun editMoment(@Path("id") momentId: String, @Body body: UpdateMomentRequest): Response<MomentResponse>

    @DELETE("v1/moments/{id}")
    suspend fun deleteMoment(@Path("id") momentId: String): Response<Unit>

    @GET("v1/moments/{id}/comments")
    suspend fun comments(@Path("id") momentId: String, @Query("cursor") cursor: String?, @Query("limit") limit: Int?): Response<CommentPage>

    @POST("v1/moments/{id}/comments")
    suspend fun addComment(@Path("id") momentId: String, @Body body: CreateCommentRequest): Response<CommentResponse>

    @PATCH("v1/moments/{id}/comments/{commentId}")
    suspend fun editComment(
        @Path("id") momentId: String,
        @Path("commentId") commentId: String,
        @Body body: UpdateCommentRequest,
    ): Response<CommentResponse>

    @DELETE("v1/moments/{id}/comments/{commentId}")
    suspend fun deleteComment(@Path("id") momentId: String, @Path("commentId") commentId: String): Response<Unit>

    @PUT("v1/moments/{id}/reaction")
    suspend fun setReaction(@Path("id") momentId: String, @Body body: SetReactionRequest): Response<ReactionSummary>

    @DELETE("v1/moments/{id}/reaction")
    suspend fun removeReaction(@Path("id") momentId: String): Response<ReactionSummary>
}

class MomentsApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : MomentsApi {
    private val service = retrofit.create(MomentsService::class.java)

    override suspend fun createMoment(familyId: String, request: CreateMomentRequest) =
        json.apiCall { service.createMoment(familyId, request) }

    override suspend fun feed(familyId: String, cursor: String?, limit: Int?) =
        json.apiCall { service.feed(familyId, cursor, limit) }

    override suspend fun moment(momentId: String) = json.apiCall { service.moment(momentId) }

    override suspend fun editMoment(momentId: String, request: UpdateMomentRequest) =
        json.apiCall { service.editMoment(momentId, request) }

    // 204 has no body: `empty` turns it into Unit.
    override suspend fun deleteMoment(momentId: String) = json.apiCall(empty = Unit) { service.deleteMoment(momentId) }

    override suspend fun comments(momentId: String, cursor: String?, limit: Int?) =
        json.apiCall { service.comments(momentId, cursor, limit) }

    override suspend fun addComment(momentId: String, request: CreateCommentRequest) =
        json.apiCall { service.addComment(momentId, request) }

    override suspend fun editComment(momentId: String, commentId: String, request: UpdateCommentRequest) =
        json.apiCall { service.editComment(momentId, commentId, request) }

    override suspend fun deleteComment(momentId: String, commentId: String) =
        json.apiCall(empty = Unit) { service.deleteComment(momentId, commentId) }

    override suspend fun setReaction(momentId: String, type: ReactionType) =
        json.apiCall { service.setReaction(momentId, SetReactionRequest(type)) }

    override suspend fun removeReaction(momentId: String) = json.apiCall { service.removeReaction(momentId) }
}
