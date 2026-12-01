package com.familyconnect.app.api.share

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import com.familyconnect.app.dto.ShareDto
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

internal interface ShareApi {
    suspend fun create(request: CreateShareRequest): ApiResult<ShareDto>
    suspend fun publish(shareId: String, request: PublishLocationRequest): ApiResult<Unit>
    suspend fun stop(shareId: String): ApiResult<Unit>
}

internal interface ShareService {
    @POST("v1/shares")
    suspend fun create(@Body request: CreateShareRequest): Response<ShareDto>

    @PUT("v1/shares/{id}/location")
    suspend fun publish(@Path("id") shareId: String, @Body request: PublishLocationRequest): Response<Unit>

    @POST("v1/shares/{id}/stop")
    suspend fun stop(@Path("id") shareId: String): Response<Unit>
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
}
