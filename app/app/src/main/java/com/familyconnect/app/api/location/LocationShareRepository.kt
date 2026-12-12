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
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

@Serializable
internal data class StopAllRequestDto(val commandId: String)

@Serializable
internal data class CreateShareRequestDto(
    val familyId: String,
    val expiry: String,
    val commandId: String,
    val recipients: List<String>? = null,
)

@Serializable
internal data class UpdateShareRequestDto(
    val visibilityMode: String,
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
    val visibilityMode: String? = null,
    val recipientIds: List<String> = emptyList(),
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

internal data class OwnShareStatus(
    val shareId: String,
    val status: String,
    val expiresAt: Instant,
    val serverTime: Instant?,
)

internal interface LocationShareRepository {
    suspend fun stopAllSharing(commandId: String): ApiResult<Unit>

    suspend fun ownShareStatus(familyId: String, userId: String, shareId: String): ApiResult<OwnShareStatus?>
    suspend fun createShare(familyId: String, expiry: Instant, commandId: String, recipients: List<String>?): ApiResult<ActiveShare>
    suspend fun publishLocation(shareId: String, sample: LocationSample): ApiResult<Unit>
    suspend fun stopShare(shareId: String): ApiResult<Unit>
    suspend fun updateRecipients(shareId: String, recipients: List<String>?): ApiResult<ActiveShare>
}

internal interface LocationShareService {
    @POST("v1/me/sharing/stop-all")
    suspend fun stopAll(@Body request: StopAllRequestDto): Response<Unit>
    @POST("v1/shares")
    suspend fun create(@Body request: CreateShareRequestDto): Response<ShareResponseDto>

    @PUT("v1/shares/{id}/location")
    suspend fun publish(@Path("id") shareId: String, @Body request: PublishLocationRequestDto): Response<Unit>

    @PATCH("v1/shares/{id}")
    suspend fun update(@Path("id") shareId: String, @Body request: UpdateShareRequestDto): Response<ShareResponseDto>

    @POST("v1/shares/{id}/stop")
    suspend fun stop(@Path("id") shareId: String): Response<Unit>
}

internal class RetrofitLocationShareRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : LocationShareRepository {
    private val service = retrofit.create(LocationShareService::class.java)
    private val locations = retrofit.create(FamilyLocationsService::class.java)

    override suspend fun stopAllSharing(commandId: String) = json.apiCall(empty = Unit) { service.stopAll(StopAllRequestDto(commandId)) }

    override suspend fun ownShareStatus(familyId: String, userId: String, shareId: String): ApiResult<OwnShareStatus?> =
        when (val result = json.apiCall { locations.locations(familyId) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val serverTime = result.value.serverTime?.let { runCatching { Instant.parse(it) }.getOrNull() }
                val own = result.value.members.firstOrNull { it.userId == userId && it.shareId == shareId }
                val status = own?.status
                val expiresAt = own?.expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                when {
                    own == null -> ApiResult.Success(null)
                    status == null || expiresAt == null -> ApiResult.Failure(ApiError.Unexpected(null, null))
                    else -> ApiResult.Success(OwnShareStatus(own.shareId, status, expiresAt, serverTime))
                }
            }
        }

    override suspend fun createShare(
        familyId: String,
        expiry: Instant,
        commandId: String,
        recipients: List<String>?,
    ): ApiResult<ActiveShare> {
        val request = CreateShareRequestDto(familyId, expiry.toString(), commandId, recipients)
        return json.apiCall { service.create(request) }.toActiveShare()
    }

    override suspend fun updateRecipients(shareId: String, recipients: List<String>?): ApiResult<ActiveShare> {
        val request = if (recipients == null) {
            UpdateShareRequestDto(visibilityMode = VISIBILITY_FAMILY)
        } else {
            UpdateShareRequestDto(visibilityMode = VISIBILITY_RECIPIENTS, recipients = recipients)
        }
        return json.apiCall { service.update(shareId, request) }.toActiveShare()
    }

    private fun ApiResult<ShareResponseDto>.toActiveShare(): ApiResult<ActiveShare> = when (this) {
        is ApiResult.Failure -> this
        is ApiResult.Success -> {
            val dto = value
            val startedAt = runCatching { Instant.parse(dto.startedAt) }.getOrNull()
            val expiresAt = runCatching { Instant.parse(dto.expiresAt) }.getOrNull()
            if (startedAt == null || expiresAt == null) {
                ApiResult.Failure(ApiError.Unexpected(null, null))
            } else {
                ApiResult.Success(
                    ActiveShare(
                        id = dto.id,
                        familyId = dto.familyId,
                        state = dto.state,
                        startedAt = startedAt,
                        expiresAt = expiresAt,
                        visibilityMode = dto.visibilityMode,
                        recipientIds = dto.recipients.orEmpty(),
                    ),
                )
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

internal const val VISIBILITY_FAMILY = "FAMILY"
internal const val VISIBILITY_RECIPIENTS = "RECIPIENTS"
