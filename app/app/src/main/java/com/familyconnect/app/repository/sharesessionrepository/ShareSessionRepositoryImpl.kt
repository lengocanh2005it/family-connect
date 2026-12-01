package com.familyconnect.app.repository.sharesessionrepository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.core.location.FusedLocationSource
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

@Singleton
internal class ShareSessionRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ShareApi,
    private val locationSource: FusedLocationSource,
) : ShareSessionRepository {
    private val active = MutableStateFlow<ActiveShare?>(null)
    override val activeShare: StateFlow<ActiveShare?> = active.asStateFlow()
    private val publishLock = Mutex()
    private var nextSeq = 0

    override suspend fun currentFix(): LocationFix {
        val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!precise && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) throw SecurityException("Location permission is off.")
        val location = withTimeout(FIX_TIMEOUT_MS) { locationSource.currentLocation(precise) }
        return LocationFix(location.latitude, location.longitude, location.accuracy.toDouble(), Instant.ofEpochMilli(location.time))
    }

    override suspend fun start(command: StartShareCommand): ApiResult<ActiveShare> {
        val request = CreateShareRequest(
            familyId = command.familyId,
            expiry = command.expiresAt.toString(),
            commandId = command.commandId,
            recipients = command.recipients,
        )
        return when (val result = api.create(request)) {
            is ApiResult.Success -> {
                val share = ActiveShare(result.value.id, Instant.parse(result.value.expiresAt))
                publishLock.withLock {
                    if (active.value?.id != share.id) nextSeq = 0
                    active.value = share
                }
                ApiResult.Success(share)
            }
            is ApiResult.Failure -> result
        }
    }

    override suspend fun publish(fix: LocationFix): ApiResult<Unit> = publishLock.withLock {
        val share = active.value ?: return ApiResult.Failure(ApiError.Unexpected(410, "NO_ACTIVE_SHARE"))
        val request = PublishLocationRequest(
            sampleId = UUID.randomUUID().toString(),
            lat = fix.lat,
            lon = fix.lon,
            accuracy = fix.accuracyMeters,
            capturedAt = fix.capturedAt.toString(),
            seq = nextSeq++,
        )
        api.publish(share.id, request).also { if (it.endsShare()) clear(share.id) }
    }

    override suspend fun stop(): ApiResult<Unit> {
        val share = active.value ?: return ApiResult.Success(Unit)
        val result = api.stop(share.id)
        if (result is ApiResult.Success || result.endsShare()) {
            clear(share.id)
            return ApiResult.Success(Unit)
        }
        return result
    }

    override fun expire(shareId: String) = clear(shareId)

    private fun clear(shareId: String) = active.update { if (it?.id == shareId) null else it }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val FIX_TIMEOUT_MS = 20_000L
    }
}

/** 410 (revoked or expired) or 404 (gone, or no longer ours): the server will never accept this share again. */
private fun ApiResult<*>.endsShare(): Boolean {
    val status = ((this as? ApiResult.Failure)?.error as? ApiError.Unexpected)?.status
    return status == 404 || status == 410
}
