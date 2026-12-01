package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import com.familyconnect.app.dto.ShareDto
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
internal class ShareSessionRepositoryImpl @Inject constructor(
    private val api: ShareApi,
    private val fixes: LocationFixSource,
    private val store: ActiveShareStore,
    private val profiles: CurrentProfileSource,
    private val clock: Clock,
) : ShareSessionRepository {
    private val active = MutableStateFlow<ActiveShare?>(null)
    override val activeShare: StateFlow<ActiveShare?> = active.asStateFlow()
    private val lock = Mutex()
    private var nextSeq = 0

    /** Bumped on every local start or forget, so a restore never applies a server answer older than them. */
    private var generation = 0L

    override suspend fun restore() {
        // Network calls happen before taking the lock. A start or stop that lands meanwhile bumps
        // [generation], and then this restore does not trust its (older) server answer.
        val seen = lock.withLock { generation }
        val me = try {
            profiles.currentProfileId()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        val running = me?.let { runningOnServer(it) }
        lock.withLock {
            val inMemory = active.value
            // Read before any forget() below, which bumps [generation] itself.
            val server = running?.takeIf { generation == seen }
            val saved = inMemory ?: try {
                store.read()
            } catch (_: IOException) {
                null
            }
            if (me == null) {
                // Not verified (offline): hide it, keep it saved (unless expired), check again on the next restore.
                if (saved != null && !saved.expiresAt.isAfter(clock.instant())) forget() else active.value = null
                return@withLock
            }
            val local = when {
                saved == null -> null
                !saved.expiresAt.isAfter(clock.instant()) -> null.also { forget() }
                // Another profile's share: drop it without stop, its token is not ours. Expiry ends it on the server.
                saved.ownerUserId != me -> null.also { forget() }
                else -> saved
            }
            when {
                // Server list unavailable: trust the verified local share (offline sign-in keeps the Stop bar).
                server == null -> {
                    active.value = local
                    // A new process carries on from the saved seq, so the server never drops its samples as old.
                    if (local != null && inMemory == null) nextSeq = readNextSeq()
                }
                // T11: the server is the truth. Keep the local share only while the server still runs it.
                local != null && server.any { it.id == local.id } -> {
                    if (inMemory == null) {
                        // A new process carries on from the saved seq; adopt() keeps it for the same share.
                        nextSeq = readNextSeq()
                        active.value = local
                    }
                    adopt(server.first { it.id == local.id })
                }
                else -> {
                    if (local != null) forget()
                    // Started on another device (or saved state lost): show it so the user can see and stop it.
                    // It is never re-created here, and nothing is published until the user shares again.
                    server.firstOrNull()?.let { adopt(it) }
                }
            }
        }
    }

    /** The caller's running shares, or null when the server cannot answer right now. */
    private suspend fun runningOnServer(me: String): List<ActiveShare>? {
        val result = try {
            api.listMyActive()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
        val shares = (result as? ApiResult.Success)?.value?.shares ?: return null
        val now = clock.instant()
        return shares.mapNotNull { dto ->
            if (dto.state != "ACTIVE" || dto.ownerUserId != me) return@mapNotNull null
            runCatching { dto.toActiveShare() }.getOrNull()?.takeIf { it.expiresAt.isAfter(now) }
        }
    }

    /** Caller holds [lock]. Shows [share] and saves it, keeping [nextSeq] when it is the same share. */
    private suspend fun adopt(share: ActiveShare) {
        if (active.value?.id != share.id) nextSeq = 0
        active.value = share
        try {
            store.write(share)
            // write() starts a fresh record, so put the seq back: it must survive process death.
            store.writeNextSeq(nextSeq)
        } catch (_: IOException) {
            // Still shown in memory; the next restore asks the server again.
        }
    }

    override suspend fun currentFix(): LocationFix = fixes.currentFix()

    override suspend fun start(command: StartShareCommand): ApiResult<ActiveShare> {
        restore()
        if (active.value != null) return ApiResult.Failure(ApiError.Unexpected(null, SHARE_ALREADY_ACTIVE))
        val request = CreateShareRequest(
            familyId = command.familyId,
            expiry = command.expiresAt.toString(),
            commandId = command.commandId,
            recipients = command.recipients,
        )
        return when (val result = api.create(request)) {
            is ApiResult.Success -> {
                val share = result.value.toActiveShare()
                lock.withLock {
                    generation++
                    nextSeq = 0
                    active.value = share
                    try {
                        store.write(share)
                    } catch (_: IOException) {
                        // Still shown in memory; only a process death in this state would lose the Stop bar.
                    }
                }
                ApiResult.Success(share)
            }
            is ApiResult.Failure -> result
        }
    }

    override suspend fun publish(fix: LocationFix): ApiResult<Unit> = lock.withLock {
        val share = active.value ?: return ApiResult.Failure(ApiError.Unexpected(null, NO_ACTIVE_SHARE))
        val request = PublishLocationRequest(
            sampleId = UUID.randomUUID().toString(),
            lat = fix.lat,
            lon = fix.lon,
            accuracy = fix.accuracyMeters,
            capturedAt = fix.capturedAt.toString(),
            seq = nextSeq++,
        )
        // Saved before sending: a seq the server may have seen is never reused, even after process death.
        try {
            store.writeNextSeq(nextSeq)
        } catch (_: IOException) {
            // Kept in memory; only a process death right now would make the next process reuse it.
        }
        api.publish(share.id, request).also { if (it.endsShare()) forget() }
    }

    override suspend fun stop(): ApiResult<Unit> {
        val share = shownOrRestored() ?: return ApiResult.Success(Unit)
        val result = api.stop(share.id)
        if (result is ApiResult.Success || result.endsShare()) {
            lock.withLock { if (active.value?.id == share.id) forget() }
            return ApiResult.Success(Unit)
        }
        return result
    }

    override suspend fun stopForSignOut() {
        val share = shownOrRestored()
        if (share != null) {
            try {
                withTimeoutOrNull(SIGN_OUT_STOP_TIMEOUT_MS) { api.stop(share.id) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Best effort: the share still ends at its expiry on the server.
            }
        }
        lock.withLock { forget() }
    }

    /**
     * The share the user sees, else the saved one. A shown share is stopped as is: re-checking `/v1/me`
     * first would hide it when that call fails and report a stop that never reached the server.
     * The server only stops the caller's own share (404 otherwise), so this never ends another profile's.
     */
    private suspend fun shownOrRestored(): ActiveShare? = active.value ?: run {
        restore()
        active.value
    }

    override suspend fun expire(shareId: String) = lock.withLock {
        if (active.value?.id == shareId) forget()
    }

    private suspend fun readNextSeq(): Int = try {
        store.readNextSeq()
    } catch (_: IOException) {
        0
    }

    /** Caller holds [lock] (or is the one-time restore). */
    private suspend fun forget() {
        generation++
        active.value = null
        try {
            store.clear()
        } catch (_: IOException) {
            // Dropped on the next restore: it is either expired or rejected by the server by then.
        }
    }

    companion object {
        const val SHARE_ALREADY_ACTIVE = "SHARE_ALREADY_ACTIVE"
        const val NO_ACTIVE_SHARE = "NO_ACTIVE_SHARE"
        private const val SIGN_OUT_STOP_TIMEOUT_MS = 5_000L
    }
}

private fun ShareDto.toActiveShare() =
    ActiveShare(id, ownerUserId, familyId, Instant.parse(expiresAt), recipients?.takeIf { it.isNotEmpty() })

/** 410 (revoked or expired) or 404 (gone, or no longer ours): the server will never accept this share again. */
private fun ApiResult<*>.endsShare(): Boolean {
    val status = ((this as? ApiResult.Failure)?.error as? ApiError.Unexpected)?.status
    return status == 404 || status == 410
}
