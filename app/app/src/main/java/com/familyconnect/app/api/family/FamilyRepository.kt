package com.familyconnect.app.api.family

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
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
internal enum class FamilyRole { OWNER, MEMBER }

@Serializable
internal data class Family(val id: String, val name: String)

@Serializable
internal data class MyFamily(val id: String, val name: String, val role: FamilyRole)

@Serializable
internal data class FamilyMember(val userId: String, val displayName: String, val role: FamilyRole)

@Serializable
internal data class CreateFamilyRequest(val name: String, val requestId: String)

internal interface FamilyRepository {
    suspend fun create(name: String, requestId: String): ApiResult<Family>
    suspend fun list(): ApiResult<List<MyFamily>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMember>>
}

internal interface FamilyService {
    @POST("v1/families")
    suspend fun create(@Body request: CreateFamilyRequest): Response<Family>

    @GET("v1/families")
    suspend fun list(): Response<List<MyFamily>>

    @GET("v1/families/{id}/members")
    suspend fun members(@Path("id") familyId: String): Response<List<FamilyMember>>
}

internal class RetrofitFamilyRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : FamilyRepository {
    private val service = retrofit.create(FamilyService::class.java)

    override suspend fun create(name: String, requestId: String) =
        json.apiCall { service.create(CreateFamilyRequest(name, requestId)) }

    override suspend fun list() = json.apiCall { service.list() }

    override suspend fun members(familyId: String) = json.apiCall { service.members(familyId) }
}
