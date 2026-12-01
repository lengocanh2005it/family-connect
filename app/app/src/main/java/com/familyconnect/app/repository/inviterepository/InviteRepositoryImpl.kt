package com.familyconnect.app.repository.inviterepository

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.ClaimInviteRequest
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.dto.CreatedInvite
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

internal interface InviteService {
    @POST("v1/invites/claim")
    suspend fun claim(@Body body: ClaimInviteRequest): Response<ClaimedFamily>

    @GET("v1/families")
    suspend fun myFamilies(): Response<List<ClaimedFamily>>

    // No body: the server default lifetime (900 s) applies.
    @POST("v1/families/{id}/invites")
    suspend fun createInvite(@Path("id") familyId: String): Response<CreatedInvite>
}

internal class InviteRepositoryImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : InviteRepository {
    private val service = retrofit.create(InviteService::class.java)

    override suspend fun claim(token: String) = json.apiCall { service.claim(ClaimInviteRequest(token)) }

    override suspend fun myFamilies() = json.apiCall { service.myFamilies() }

    override suspend fun createInvite(familyId: String) = json.apiCall { service.createInvite(familyId) }
}
