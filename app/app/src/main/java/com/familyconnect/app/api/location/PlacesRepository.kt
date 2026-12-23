package com.familyconnect.app.api.location

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import javax.inject.Inject
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.*

@Serializable internal enum class PlaceVisibility { PRIVATE, SHARED }
@Serializable internal enum class CheckInType { IN, OUT }
@Serializable internal enum class CheckInSource { MANUAL }
@Serializable internal enum class CheckInVerification { VERIFIED, UNVERIFIED }

@Serializable
internal data class PlaceInput(
    val name: String,
    val lat: Double,
    val lon: Double,
    val radius: Int,
    val visibility: PlaceVisibility,
    val description: String? = null,
)

@Serializable
internal data class SavedPlace(
    val id: String,
    val familyId: String,
    val createdBy: String,
    val createdAt: String,
    val name: String,
    val description: String?,
    val lat: Double,
    val lon: Double,
    val radius: Int,
    val visibility: PlaceVisibility,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class CheckInInput(
    val placeId: String,
    val requestId: String,
    val type: CheckInType,
    @EncodeDefault val source: CheckInSource = CheckInSource.MANUAL,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracy: Double? = null,
)

@Serializable
internal data class CheckInEvent(
    val id: String,
    val familyId: String,
    val userId: String,
    val placeId: String?,
    val type: CheckInType,
    val source: CheckInSource,
    val verification: CheckInVerification,
    val createdAt: String,
)

@Serializable
internal data class CheckInPage(val items: List<CheckInEvent>, val nextCursor: String?)

internal interface PlacesRepository {
    suspend fun places(familyId: String): ApiResult<List<SavedPlace>>
    suspend fun create(familyId: String, input: PlaceInput): ApiResult<SavedPlace>
    suspend fun delete(familyId: String, placeId: String): ApiResult<Unit>
    suspend fun timeline(familyId: String, cursor: String?): ApiResult<CheckInPage>
    /** [session] pins a queued check-in to the account that made it. */
    suspend fun checkIn(familyId: String, input: CheckInInput, session: AccessToken? = null): ApiResult<CheckInEvent>
}

internal interface PlacesService {
    @GET("v1/families/{id}/places")
    suspend fun places(@Path("id") familyId: String): Response<List<SavedPlace>>

    @POST("v1/families/{id}/places")
    suspend fun create(@Path("id") familyId: String, @Body input: PlaceInput): Response<SavedPlace>

    @DELETE("v1/families/{id}/places/{placeId}")
    suspend fun delete(@Path("id") familyId: String, @Path("placeId") placeId: String): Response<Unit>

    @GET("v1/families/{id}/checkins")
    suspend fun timeline(@Path("id") familyId: String, @Query("cursor") cursor: String?): Response<CheckInPage>

    @POST("v1/families/{id}/checkins")
    suspend fun checkIn(
        @Path("id") familyId: String, @Body input: CheckInInput, @Tag session: AccessToken?,
    ): Response<CheckInEvent>
}

internal class RetrofitPlacesRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : PlacesRepository {
    private val service = retrofit.create(PlacesService::class.java)

    override suspend fun places(familyId: String) = json.apiCall { service.places(familyId) }
    override suspend fun create(familyId: String, input: PlaceInput) = json.apiCall { service.create(familyId, input) }
    override suspend fun delete(familyId: String, placeId: String) = json.apiCall(Unit) {
        service.delete(familyId, placeId)
    }
    override suspend fun timeline(familyId: String, cursor: String?) = json.apiCall {
        service.timeline(familyId, cursor)
    }
    override suspend fun checkIn(familyId: String, input: CheckInInput, session: AccessToken?) =
        json.apiCall { service.checkIn(familyId, input, session) }
}
