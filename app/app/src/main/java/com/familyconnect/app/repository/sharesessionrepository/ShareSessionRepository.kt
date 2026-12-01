package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.core.network.ApiResult
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow

/** One GPS fix to publish. */
internal data class LocationFix(val lat: Double, val lon: Double, val accuracyMeters: Double, val capturedAt: Instant)

/** The share this device is publishing to. Kept in memory only (see the PR notes). */
internal data class ActiveShare(val id: String, val expiresAt: Instant)

/** `POST /v1/shares` input. A retry must reuse the whole command, not only [commandId]. */
internal data class StartShareCommand(
    val familyId: String,
    val expiresAt: Instant,
    val commandId: String,
    val recipients: List<String>? = null,
)

internal interface ShareSessionRepository {
    val activeShare: StateFlow<ActiveShare?>

    /** One fix with a timeout. Throws when permission is missing, the fix times out or GPS is off. */
    suspend fun currentFix(): LocationFix

    /** Creates the share and makes it [activeShare]. */
    suspend fun start(command: StartShareCommand): ApiResult<ActiveShare>

    /** Sends [fix] to the active share with a new `sampleId` and the next `seq`. 404/410 end the share locally. */
    suspend fun publish(fix: LocationFix): ApiResult<Unit>

    /** Stops the active share. Idempotent on the server; 404 also ends it locally. */
    suspend fun stop(): ApiResult<Unit>

    /** Forgets [shareId] once its expiry has passed; the server already rejects its updates. */
    fun expire(shareId: String)
}
