package com.familyconnect.app.api.privacy

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CreateDeletionRequest
import com.familyconnect.app.dto.DeletionRequestDto
import com.familyconnect.app.dto.MyPrivacyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.UpdateOwnProfileRequest
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

/** Settings and privacy routes (F22, W3-N1/N2). */
interface PrivacyApi {
    suspend fun privacy(): ApiResult<MyPrivacyDto>

    /** `PATCH /v1/me`: only the display name changes. */
    suspend fun rename(displayName: String): ApiResult<OwnProfileDto>

    /** `POST /v1/shares/{id}/stop`: `204`, idempotent. */
    suspend fun stopShare(shareId: String): ApiResult<Unit>

    /** `201` new or `200` already pending. Only stored on the server. */
    suspend fun requestDeletion(): ApiResult<DeletionRequestDto>
}

internal interface PrivacyService {
    @GET("v1/me/privacy")
    suspend fun privacy(): Response<MyPrivacyDto>

    @PATCH("v1/me")
    suspend fun rename(@Body body: UpdateOwnProfileRequest): Response<OwnProfileDto>

    @POST("v1/shares/{id}/stop")
    suspend fun stopShare(@Path("id") shareId: String): Response<Unit>

    @POST("v1/me/deletion-requests")
    suspend fun requestDeletion(@Body body: CreateDeletionRequest): Response<DeletionRequestDto>
}

class PrivacyApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : PrivacyApi {
    private val service = retrofit.create(PrivacyService::class.java)

    override suspend fun privacy() = json.apiCall { service.privacy() }

    override suspend fun rename(displayName: String) = json.apiCall { service.rename(UpdateOwnProfileRequest(displayName)) }

    // 204 has no body: `empty` turns it into Unit.
    override suspend fun stopShare(shareId: String) = json.apiCall(empty = Unit) { service.stopShare(shareId) }

    override suspend fun requestDeletion() = json.apiCall { service.requestDeletion(CreateDeletionRequest()) }
}
