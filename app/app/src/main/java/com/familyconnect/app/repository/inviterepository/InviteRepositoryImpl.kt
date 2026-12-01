package com.familyconnect.app.repository.inviterepository

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.ClaimInviteRequest
import com.familyconnect.app.dto.ClaimedFamily
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST

internal interface InviteService {
    @POST("v1/invites/claim")
    suspend fun claim(@Body body: ClaimInviteRequest): Response<ClaimedFamily>
}

internal class InviteRepositoryImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : InviteRepository {
    private val service = retrofit.create(InviteService::class.java)

    override suspend fun claim(token: String) = json.apiCall { service.claim(ClaimInviteRequest(token)) }
}
