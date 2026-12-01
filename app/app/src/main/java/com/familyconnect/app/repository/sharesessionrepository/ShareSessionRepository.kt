package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.core.network.ApiResult
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow

/** One GPS fix to publish. */
internal data class LocationFix(val lat: Double, val lon: Double, val accuracyMeters: Double, val capturedAt: Instant)

/**
 * The share this device is publishing to. Persisted, so the user can always see and stop it.
 * [ownerUserId] is the profile that started it: only that profile ever sees it again.
 * [recipients] is null when the whole family can see it.
 */
internal data class ActiveShare(
    val id: String,
    val ownerUserId: String,
    val familyId: String,
    val expiresAt: Instant,
    val recipients: List<String>? = null,
)

/** `POST /v1/shares` input. A retry must reuse the whole command, not only [commandId]. */
internal data class StartShareCommand(
    val familyId: String,
    val expiresAt: Instant,
    val commandId: String,
    val recipients: List<String>? = null,
)

internal interface ShareSessionRepository {
    val activeShare: StateFlow<ActiveShare?>

    /**
     * Shows the saved share only if it belongs to the signed-in profile (`/v1/me`) and has not expired.
     * Another profile's share is dropped locally without calling stop: its token is not ours, and the
     * server ends it at expiry. Call again whenever a screen opens; it re-checks the profile each time.
     *
     * T11 (sign-in, app start): then reconciles with `GET /v1/shares?owner=me&active=true`, the server
     * being the truth. A saved share the server no longer runs is dropped. When nothing is saved for this
     * profile, the server's newest running share is shown so it can be stopped; it is never re-created.
     * Offline, the verified saved share is kept.
     */
    suspend fun restore()

    /** One fix with a timeout. Throws when permission is missing, the fix times out or GPS is off. */
    suspend fun currentFix(): LocationFix

    /** Creates the share and makes it [activeShare]. Refused while another share is active: stop it first. */
    suspend fun start(command: StartShareCommand): ApiResult<ActiveShare>

    /** Sends [fix] to the active share with a new `sampleId` and the next `seq`. 404/410 end the share locally. */
    suspend fun publish(fix: LocationFix): ApiResult<Unit>

    /** Stops the active share. Idempotent on the server; 404/410 also end it locally. */
    suspend fun stop(): ApiResult<Unit>

    /** Before sign-out: try to stop the share on the server (best effort), then always forget it locally. */
    suspend fun stopForSignOut()

    /** Forgets [shareId] once its expiry has passed; the server already rejects its updates. */
    suspend fun expire(shareId: String)
}
