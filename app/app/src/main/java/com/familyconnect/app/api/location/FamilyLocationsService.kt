package com.familyconnect.app.api.location

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path

@Serializable
internal data class MemberLocationDto(
    val userId: String,
    val shareId: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracy: Double? = null,
    val capturedAt: String? = null,
    val receivedAt: String? = null,
    val freshness: String,
    val accuracyLow: Boolean = false,
    val batteryPct: Int? = null,
    val status: String? = null,
    val expiresAt: String? = null,
    val statusText: String? = null,
    val statusEmoji: String? = null,
    val statusExpiresAt: String? = null,
)

@Serializable
internal data class FamilyLocationsResponseDto(
    val familyId: String,
    val members: List<MemberLocationDto>,
    val serverTime: String? = null,
)

internal interface FamilyLocationsService {
    @GET("v1/families/{id}/locations")
    suspend fun locations(@Path("id") familyId: String): Response<FamilyLocationsResponseDto>
}
