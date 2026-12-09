package com.familyconnect.app.api.profile

import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.MyFamily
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
import retrofit2.http.PATCH
import retrofit2.http.POST

@Serializable
internal data class LocationViewerDto(val userId: String, val displayName: String)

@Serializable
internal data class PrivacyShareDto(
    val id: String, val familyId: String, val state: String, val visibilityMode: String,
    val recipients: List<String>, val startedAt: String, val expiresAt: String,
    val viewers: List<LocationViewerDto>,
)

@Serializable
internal data class PrivacyOverviewDto(val sessions: List<PrivacyShareDto>, val viewers: List<LocationViewerDto>, val updatedAt: String)

@Serializable
internal data class DeletionReceiptDto(val requestId: String, val state: String, val createdAt: String, val resolvedAt: String?)

@Serializable
internal data class UpdateProfileDto(val displayName: String)

@Serializable
internal data class RequestDeletionDto(val requestId: String)

internal interface SettingsService {
    @GET("v1/me/privacy") suspend fun privacy(): Response<PrivacyOverviewDto>
    @PATCH("v1/me") suspend fun update(@Body body: UpdateProfileDto): Response<OwnProfileDto>
    @POST("v1/me/deletion-requests") suspend fun deletion(@Body body: RequestDeletionDto): Response<DeletionReceiptDto>
}

internal interface SettingsRepository {
    suspend fun profile(): ApiResult<OwnProfileDto>
    suspend fun families(): ApiResult<List<MyFamily>>
    suspend fun privacy(): ApiResult<PrivacyOverviewDto>
    suspend fun updateName(name: String): ApiResult<OwnProfileDto>
    suspend fun requestDeletion(requestId: String): ApiResult<DeletionReceiptDto>
}

internal class RetrofitSettingsRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
    private val families: FamilyRepository,
) : SettingsRepository {
    private val profileService = retrofit.create(ProfileService::class.java)
    private val service = retrofit.create(SettingsService::class.java)
    override suspend fun profile() = json.apiCall { profileService.me() }
    override suspend fun families() = families.list(networkOnly = true)
    override suspend fun privacy() = json.apiCall { service.privacy() }
    override suspend fun updateName(name: String) = json.apiCall { service.update(UpdateProfileDto(name)) }
    override suspend fun requestDeletion(requestId: String) = json.apiCall { service.deletion(RequestDeletionDto(requestId)) }
}
