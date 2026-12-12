package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.api.location.LocationSample
import com.familyconnect.app.api.location.LocationShareRepository
import com.familyconnect.app.api.location.OwnShareStatus
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.time.Instant

internal val FAKE_SHARE_STARTED: Instant = Instant.parse("2026-11-28T10:00:00Z")
internal val FAKE_SHARE_EXPIRES: Instant = Instant.parse("2026-11-28T10:30:00Z")

internal data class CreateCall(val familyId: String, val expiry: Instant, val commandId: String, val recipients: List<String>?)

internal data class UpdateCall(val shareId: String, val recipients: List<String>?)

internal class FakeLocationShareRepository : LocationShareRepository {
    val creates = mutableListOf<CreateCall>()
    val publishes = mutableListOf<Pair<String, LocationSample>>()
    val stops = mutableListOf<String>()
    val stopAllCommands = mutableListOf<String>()
    var stopAllResult: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    var createResult: suspend () -> ApiResult<ActiveShare> =
        { ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
    var publishResult: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    var stopResult: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    val updates = mutableListOf<UpdateCall>()
    var updateResult: suspend (UpdateCall) -> ApiResult<ActiveShare> = { call ->
        ApiResult.Success(
            ActiveShare(
                id = call.shareId,
                familyId = "family-1",
                state = "ACTIVE",
                startedAt = FAKE_SHARE_STARTED,
                expiresAt = FAKE_SHARE_EXPIRES,
                visibilityMode = if (call.recipients == null) "FAMILY" else "RECIPIENTS",
                recipientIds = call.recipients.orEmpty(),
            ),
        )
    }

    override suspend fun createShare(familyId: String, expiry: Instant, commandId: String, recipients: List<String>?): ApiResult<ActiveShare> {
        creates += CreateCall(familyId, expiry, commandId, recipients)
        return createResult()
    }

    override suspend fun publishLocation(shareId: String, sample: LocationSample): ApiResult<Unit> {
        publishes += shareId to sample
        return publishResult()
    }

    override suspend fun stopShare(shareId: String): ApiResult<Unit> {
        stops += shareId
        return stopResult()
    }

    val ownShareCalls = mutableListOf<Triple<String, String, String>>()
    var ownShareResult: suspend (familyId: String, userId: String, shareId: String) -> ApiResult<OwnShareStatus?> =
        { _, _, _ -> ApiResult.Failure(ApiError.Network) }

    override suspend fun ownShareStatus(familyId: String, userId: String, shareId: String): ApiResult<OwnShareStatus?> {
        ownShareCalls += Triple(familyId, userId, shareId)
        return ownShareResult(familyId, userId, shareId)
    }

    override suspend fun stopAllSharing(commandId: String): ApiResult<Unit> {
        stopAllCommands += commandId
        return stopAllResult()
    }

    override suspend fun updateRecipients(shareId: String, recipients: List<String>?): ApiResult<ActiveShare> {
        val call = UpdateCall(shareId, recipients)
        updates += call
        return updateResult(call)
    }
}

internal class FakeLocationFixSource(
    var fix: suspend (precise: Boolean) -> LocationFix = { LocationFix(10.0, 106.0, 12.5f) },
) : LocationFixSource {
    var calls = 0
    override suspend fun current(precise: Boolean): LocationFix {
        calls++
        return fix(precise)
    }
}

internal class FakeActiveShareStore : ActiveShareStore {
    private val records = mutableMapOf<String, LocationSharingState.Active>()
    private val pendingCreates = mutableMapOf<String, PendingCreateShare>()
    private val pendingStops = mutableMapOf<String, PendingStopAll>()
    var failRead: Boolean = false
    var onRead: suspend () -> Unit = {}

    override suspend fun read(userId: String): LocationSharingState.Active? {
        onRead()
        if (failRead) throw java.io.IOException("disk error")
        return records[userId]
    }

    override suspend fun write(userId: String, active: LocationSharingState.Active?) {
        if (active == null) records.remove(userId) else records[userId] = active
    }

    override suspend fun readPendingCreate(userId: String): PendingCreateShare? = pendingCreates[userId]

    override suspend fun writePendingCreate(userId: String, pending: PendingCreateShare?) {
        if (pending == null) pendingCreates.remove(userId) else pendingCreates[userId] = pending
    }

    override suspend fun readPendingStopAll(userId: String) = pendingStops[userId]

    override suspend fun writePendingStopAll(userId: String, pending: PendingStopAll?) {
        if (pending == null) pendingStops.remove(userId) else pendingStops[userId] = pending
    }
}
