package com.familyconnect.app.api.share

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import com.familyconnect.app.dto.ShareDto
import com.familyconnect.app.dto.ShareListDto
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

internal interface ShareApi {
    suspend fun create(request: CreateShareRequest): ApiResult<ShareDto>
    suspend fun publish(shareId: String, request: PublishLocationRequest): ApiResult<Unit>
    suspend fun stop(shareId: String): ApiResult<Unit>

    /** The signed-in profile's shares that are still running on the server (T11 reconciliation). */
    suspend fun listMyActive(): ApiResult<ShareListDto>
}

internal interface ShareService {
    @POST("v1/shares")
    suspend fun create(@Body request: CreateShareRequest): Response<ShareDto>

    @PUT("v1/shares/{id}/location")
    suspend fun publish(@Path("id") shareId: String, @Body request: PublishLocationRequest): Response<Unit>

    @POST("v1/shares/{id}/stop")
    suspend fun stop(@Path("id") shareId: String): Response<Unit>

    @GET("v1/shares")
    suspend fun list(@Query("owner") owner: String, @Query("active") active: String): Response<ShareListDto>
}

internal class ShareApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : ShareApi {
    private val service = retrofit.create(ShareService::class.java)

    override suspend fun create(request: CreateShareRequest) = json.apiCall { service.create(request) }

    override suspend fun publish(shareId: String, request: PublishLocationRequest) =
        json.apiCall(empty = Unit) { service.publish(shareId, request) }

    override suspend fun stop(shareId: String) = json.apiCall(empty = Unit) { service.stop(shareId) }

    override suspend fun listMyActive() = json.apiCall { service.list(owner = "me", active = "true") }
}
