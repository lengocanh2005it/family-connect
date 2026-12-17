package com.familyconnect.app.api.moments

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
internal data class MomentAuthorDto(val id: String, val displayName: String, val avatarPath: String?)

@Serializable
internal data class MomentMediaDto(
    val id: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sortOrder: Int,
)

@Serializable
internal data class MomentDto(
    val id: String,
    val familyId: String,
    val authorId: String,
    val requestId: String,
    val author: MomentAuthorDto,
    val caption: String?,
    val placeName: String?,
    val lat: Double?,
    val lon: Double?,
    val momentAt: String,
    val createdAt: String,
    val updatedAt: String,
    val media: List<MomentMediaDto>,
    val commentCount: Int,
    val reactionCounts: Map<String, Int>,
    val myReaction: String? = null,
)

@Serializable
internal data class MomentPageDto(val items: List<MomentDto>, val nextCursor: String?)

@Serializable
internal data class CommentDto(
    val id: String,
    val momentId: String,
    val authorId: String,
    val author: MomentAuthorDto,
    val body: String,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
internal data class CommentPageDto(val items: List<CommentDto>, val nextCursor: String? = null)

@Serializable
internal data class CommentBodyDto(val body: String, val clientCommentId: String? = null)

@Serializable
internal data class ReactionBodyDto(val type: String)

@Serializable
internal data class ReactionStateDto(
    val reactionCounts: Map<String, Int> = emptyMap(),
    val myReaction: String? = null,
)

internal interface MomentsService {
    @GET("v1/families/{id}/moments")
    suspend fun list(
        @Path("id") familyId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): Response<MomentPageDto>

    @PATCH("v1/moments/{id}")
    suspend fun update(@Path("id") momentId: String, @Body body: JsonObject): Response<MomentDto>

    @DELETE("v1/moments/{id}")
    suspend fun delete(@Path("id") momentId: String): Response<Unit>

    @GET("v1/moments/{id}/comments")
    suspend fun comments(
        @Path("id") momentId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): Response<CommentPageDto>

    @POST("v1/moments/{id}/comments")
    suspend fun addComment(@Path("id") momentId: String, @Body body: CommentBodyDto): Response<CommentDto>

    @PATCH("v1/comments/{id}")
    suspend fun editComment(@Path("id") commentId: String, @Body body: CommentBodyDto): Response<CommentDto>

    @DELETE("v1/comments/{id}")
    suspend fun deleteComment(@Path("id") commentId: String): Response<Unit>

    @PUT("v1/moments/{id}/reaction")
    suspend fun setReaction(@Path("id") momentId: String, @Body body: ReactionBodyDto): Response<ReactionStateDto>

    @DELETE("v1/moments/{id}/reaction")
    suspend fun removeReaction(@Path("id") momentId: String): Response<ReactionStateDto>
}
