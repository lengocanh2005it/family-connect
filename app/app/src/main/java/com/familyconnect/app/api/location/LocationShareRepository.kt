package com.familyconnect.app.api.location

import com.familyconnect.app.core.location.InstantSerializer
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import java.time.Instant
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

@Serializable
internal data class CreateShareRequestDto(
    val familyId: String,
    val expiry: String,
    val commandId: String,
    val recipients: List<String>? = null,
)

@Serializable
internal data class ShareResponseDto(
    val id: String,
    val familyId: String,
    val ownerUserId: String,
    val state: String,
    val visibilityMode: String,
    val startedAt: String,
    val expiresAt: String,
    val revokedAt: String? = null,
    val recipients: List<String>? = null,
)

@Serializable
internal data class PublishLocationRequestDto(
    val sampleId: String,
    val lat: Double,
    val lon: Double,
    val accuracy: Double,
    val capturedAt: String,
    val seq: Int,
    val batteryPct: Int? = null,
)

internal data class ActiveShare(
    val id: String,
    val familyId: String,
    val state: String,
    val startedAt: Instant,
    val expiresAt: Instant,
)

@Serializable
internal data class LocationSample(
    val sampleId: String,
    val seq: Int,
    val lat: Double,
    val lon: Double,
    val accuracy: Double,
    @Serializable(with = InstantSerializer::class) val capturedAt: Instant,
    val batteryPct: Int? = null,
)

internal interface LocationShareRepository {
    suspend fun createShare(familyId: String, expiry: Instant, commandId: String, recipients: List<String>?): ApiResult<ActiveShare>
    suspend fun publishLocation(shareId: String, sample: LocationSample): ApiResult<Unit>
    suspend fun stopShare(shareId: String): ApiResult<Unit>
}

internal interface LocationShareService {
    @POST("v1/shares")
    suspend fun create(@Body request: CreateShareRequestDto): Response<ShareResponseDto>

    @PUT("v1/shares/{id}/location")
    suspend fun publish(@Path("id") shareId: String, @Body request: PublishLocationRequestDto): Response<Unit>

    @POST("v1/shares/{id}/stop")
    suspend fun stop(@Path("id") shareId: String): Response<Unit>
}

internal class RetrofitLocationShareRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : LocationShareRepository {
    private val service = retrofit.create(LocationShareService::class.java)

    override suspend fun createShare(
        familyId: String,
        expiry: Instant,
        commandId: String,
        recipients: List<String>?,
    ): ApiResult<ActiveShare> {
        val request = CreateShareRequestDto(familyId, expiry.toString(), commandId, recipients)
        return when (val result = json.apiCall { service.create(request) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val dto = result.value
                val startedAt = runCatching { Instant.parse(dto.startedAt) }.getOrNull()
                    ?: return ApiResult.Failure(ApiError.Unexpected(null, null))
                val expiresAt = runCatching { Instant.parse(dto.expiresAt) }.getOrNull()
                    ?: return ApiResult.Failure(ApiError.Unexpected(null, null))
                ApiResult.Success(ActiveShare(dto.id, dto.familyId, dto.state, startedAt, expiresAt))
            }
        }
    }

    override suspend fun publishLocation(shareId: String, sample: LocationSample) = json.apiCall(empty = Unit) {
        service.publish(
            shareId,
            PublishLocationRequestDto(
                sampleId = sample.sampleId,
                lat = sample.lat,
                lon = sample.lon,
                accuracy = sample.accuracy,
                capturedAt = sample.capturedAt.toString(),
                seq = sample.seq,
                batteryPct = sample.batteryPct,
            ),
        )
    }

    override suspend fun stopShare(shareId: String) = json.apiCall(empty = Unit) { service.stop(shareId) }
}
