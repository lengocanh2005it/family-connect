package com.familyconnect.app.api.family

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.TransferOwnershipRequest
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

internal interface FamilyService {
    @GET("v1/me")
    suspend fun me(): Response<OwnProfileDto>

    @POST("v1/families")
    suspend fun createFamily(@Body request: CreateFamilyRequest): Response<FamilyDto>

    @GET("v1/families")
    suspend fun myFamilies(): Response<List<MyFamilyDto>>

    @GET("v1/families/{id}/members")
    suspend fun members(@Path("id") familyId: String): Response<List<FamilyMemberDto>>

    @GET("v1/families/{id}/locations")
    suspend fun locations(@Path("id") familyId: String): Response<FamilyLocationsResponse>

    @POST("v1/families/{id}/leave")
    suspend fun leave(@Path("id") familyId: String): Response<Unit>

    @POST("v1/families/{id}/transfer-ownership")
    suspend fun transferOwnership(@Path("id") familyId: String, @Body request: TransferOwnershipRequest): Response<Unit>

    @DELETE("v1/families/{id}/members/{userId}")
    suspend fun removeMember(@Path("id") familyId: String, @Path("userId") userId: String): Response<Unit>
}

class FamilyApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : FamilyApi {
    private val service = retrofit.create(FamilyService::class.java)

    override suspend fun me() = json.apiCall { service.me() }

    override suspend fun createFamily(request: CreateFamilyRequest) = json.apiCall { service.createFamily(request) }

    override suspend fun myFamilies() = json.apiCall { service.myFamilies() }

    override suspend fun members(familyId: String) = json.apiCall { service.members(familyId) }

    override suspend fun locations(familyId: String) = json.apiCall { service.locations(familyId) }

    override suspend fun leave(familyId: String) = json.apiCall(empty = Unit) { service.leave(familyId) }

    override suspend fun transferOwnership(familyId: String, request: TransferOwnershipRequest) =
        json.apiCall(empty = Unit) { service.transferOwnership(familyId, request) }

    override suspend fun removeMember(familyId: String, userId: String) =
        json.apiCall(empty = Unit) { service.removeMember(familyId, userId) }
}
