package com.familyconnect.app.api.places

import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.CheckinPage
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.CreateCheckinRequest
import com.familyconnect.app.dto.CreateSavedPlaceRequest
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.dto.UpdateSavedPlaceRequest
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

internal interface PlacesService {
    @GET("v1/families/{id}/places")
    suspend fun places(@Path("id") familyId: String): Response<List<SavedPlaceResponse>>

    @POST("v1/families/{id}/places")
    suspend fun createPlace(@Path("id") familyId: String, @Body body: CreateSavedPlaceRequest): Response<SavedPlaceResponse>

    @PATCH("v1/families/{id}/places/{placeId}")
    suspend fun updatePlace(
        @Path("id") familyId: String,
        @Path("placeId") placeId: String,
        @Body body: UpdateSavedPlaceRequest,
    ): Response<SavedPlaceResponse>

    @DELETE("v1/families/{id}/places/{placeId}")
    suspend fun deletePlace(@Path("id") familyId: String, @Path("placeId") placeId: String): Response<Unit>

    @POST("v1/families/{id}/checkins")
    suspend fun checkin(@Path("id") familyId: String, @Body body: CreateCheckinRequest): Response<CheckinResponse>

    @GET("v1/families/{id}/checkins")
    suspend fun timeline(@Path("id") familyId: String, @Query("cursor") cursor: String?, @Query("limit") limit: Int?): Response<CheckinPage>
}

class PlacesApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : PlacesApi {
    private val service = retrofit.create(PlacesService::class.java)

    override suspend fun places(familyId: String) = json.apiCall { service.places(familyId) }

    override suspend fun createPlace(familyId: String, request: CreateSavedPlaceRequest) =
        json.apiCall { service.createPlace(familyId, request) }

    override suspend fun updatePlace(familyId: String, placeId: String, request: UpdateSavedPlaceRequest) =
        json.apiCall { service.updatePlace(familyId, placeId, request) }

    // 204 has no body: `empty` turns it into Unit.
    override suspend fun deletePlace(familyId: String, placeId: String) =
        json.apiCall(empty = Unit) { service.deletePlace(familyId, placeId) }

    override suspend fun checkin(familyId: String, request: CreateCheckinRequest) = json.apiCall { service.checkin(familyId, request) }

    override suspend fun timeline(familyId: String, cursor: String?, limit: Int?) =
        json.apiCall { service.timeline(familyId, cursor, limit) }
}
