package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.AccessToken
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Tag

@Serializable
internal data class UploadedMedia(val id: String)

@Serializable
internal data class CreateMomentRequest(
    val requestId: String,
    val caption: String? = null,
    val mediaIds: List<String>? = null,
    val placeName: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val momentAt: String? = null,
)

@Serializable
internal data class CreatedMoment(val id: String)

internal interface MomentUploadService {
    @Multipart
    @POST("v1/families/{id}/media")
    suspend fun upload(
        @Path("id") familyId: String,
        @Part file: MultipartBody.Part,
        @Tag session: AccessToken?,
    ): Response<UploadedMedia>

    @POST("v1/families/{id}/moments")
    suspend fun create(
        @Path("id") familyId: String,
        @Body request: CreateMomentRequest,
        @Tag session: AccessToken?,
    ): Response<CreatedMoment>
}
