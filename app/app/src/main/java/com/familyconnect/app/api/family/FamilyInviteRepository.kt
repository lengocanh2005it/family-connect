package com.familyconnect.app.api.family

import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.di.AuthenticatedApi
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
internal class FamilyInvite(val token: String, val expiresAt: String)

@Serializable
internal class ClaimFamilyInviteRequest(val token: String)

@Serializable
internal class InvitePreview(val familyName: String, val inviterName: String, val expiresAt: String)

internal interface FamilyInviteRepository {
    suspend fun createInvite(familyId: String): ApiResult<FamilyInvite>
    suspend fun preview(token: String): ApiResult<InvitePreview>
    suspend fun claim(token: String): ApiResult<MyFamily>
}

internal interface FamilyInviteService {
    @POST("v1/families/{id}/invites")
    suspend fun createInvite(@Path("id") familyId: String): Response<FamilyInvite>

    @POST("v1/invites/preview")
    suspend fun preview(@Body request: ClaimFamilyInviteRequest): Response<InvitePreview>

    @POST("v1/invites/claim")
    suspend fun claim(@Body request: ClaimFamilyInviteRequest): Response<MyFamily>
}

internal class RetrofitFamilyInviteRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
    private val dao: CacheDao,
    private val purger: CachePurger,
    private val realtime: RealtimeHints,
) : FamilyInviteRepository {
    private val service = retrofit.create(FamilyInviteService::class.java)

    override suspend fun createInvite(familyId: String): ApiResult<FamilyInvite> {
        val result = json.apiCall { service.createInvite(familyId) }
        if (result.isNotFound) purger.purgeFamily(familyId)
        return result
    }

    override suspend fun preview(token: String): ApiResult<InvitePreview> =
        json.apiCall { service.preview(ClaimFamilyInviteRequest(token)) }

    override suspend fun claim(token: String): ApiResult<MyFamily> {
        val result = json.apiCall { service.claim(ClaimFamilyInviteRequest(token)) }
        if (result is ApiResult.Success) {
            dao.invalidateFamilies()
            realtime.reconnect()
        }
        return result
    }
}
