package com.familyconnect.app.core.outbox

import com.familyconnect.app.core.network.ApiError
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one send attempt did. */
sealed interface OutboxResult {
    data object Sent : OutboxResult

    /** A temporary failure (offline, timeout, 408, 429, 5xx): try again later with the same key. */
    data class Retry(val error: String) : OutboxResult

    /** The server refused the command (another 4xx), or it cannot be sent any more: wait for the user. */
    data class Failed(val error: String) : OutboxResult
}

/** Sends the commands of one [kind]. Register an implementation with `@IntoSet` to plug a new kind in. */
interface OutboxHandler {
    val kind: String

    /** Sends [entry] once. [savePayload] keeps progress (an uploaded media id) for the next attempt. */
    suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit): OutboxResult

    /** Deletes what [entry] keeps outside the table (a photo file). Called when it is sent or discarded. */
    suspend fun cleanUp(entry: OutboxEntity) = Unit
}

/** Runs the outbox in the background. The WorkManager implementation needs network and backs off. */
interface OutboxScheduler {
    fun schedule()
    fun cancel()
}

/**
 * The F21 outbox: commands written while offline (or before the server answered) are kept in
 * `sync_outbox` and sent in order by [drain], with the same idempotency key on every attempt.
 */
@Singleton
class Outbox @Inject constructor(
    private val dao: OutboxDao,
    private val handlers: Set<@JvmSuppressWildcards OutboxHandler>,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
) {
    private val draining = Mutex()

    fun observe(scope: String): Flow<List<OutboxEntity>> = dao.observe(scope)

    suspend fun enqueue(kind: String, key: String, scope: String, payload: String) {
        dao.insert(OutboxEntity(key, kind, scope, payload, OutboxState.QUEUED, 0, null, clock.millis()))
        scheduler.schedule()
    }

    /** Queues a FAILED row again, with the same key. */
    suspend fun retry(key: String) {
        val entry = dao.get(key)?.takeIf { it.state == OutboxState.FAILED } ?: return
        dao.update(entry.copy(state = OutboxState.QUEUED, lastError = null))
        scheduler.schedule()
    }

    /** Drops a FAILED row: the user gave up on it. */
    suspend fun discard(key: String) {
        val entry = dao.get(key)?.takeIf { it.state == OutboxState.FAILED } ?: return
        dao.delete(key)
        handlerFor(entry)?.cleanUp(entry)
    }

    /**
     * Sends every due row, oldest first. Stops at the first temporary failure, since the rest would
     * fail the same way, and returns true so the caller tries again later. A row that keeps failing
     * becomes FAILED after [MAX_ATTEMPTS] attempts.
     */
    suspend fun drain(): Boolean = draining.withLock {
        for (due in dao.due()) {
            val entry = due.copy(state = OutboxState.SENDING, attemptCount = due.attemptCount + 1)
            dao.update(entry)
            var current = entry
            val handler = handlerFor(entry)
            val result = handler?.send(entry) { payload ->
                current = current.copy(payload = payload)
                dao.update(current)
            } ?: OutboxResult.Failed(UNKNOWN_KIND)
            when (result) {
                OutboxResult.Sent -> {
                    dao.delete(entry.key)
                    handler?.cleanUp(current)
                }
                is OutboxResult.Failed -> dao.update(current.copy(state = OutboxState.FAILED, lastError = result.error))
                is OutboxResult.Retry -> {
                    val gaveUp = current.attemptCount >= MAX_ATTEMPTS
                    dao.update(current.copy(state = if (gaveUp) OutboxState.FAILED else OutboxState.QUEUED, lastError = result.error))
                    if (!gaveUp) return@withLock true
                }
            }
        }
        false
    }

    private fun handlerFor(entry: OutboxEntity) = handlers.firstOrNull { it.kind == entry.kind }

    companion object {
        const val MAX_ATTEMPTS = 10
        const val UNKNOWN_KIND = "UNKNOWN_KIND"

        /**
         * Network, 401 (the session refresh failed for now), 408, 429 and 5xx are worth retrying. Any
         * other 4xx (including 404 after a revoke) is final, so nothing is re-sent to a family the
         * user left.
         */
        fun result(error: ApiError): OutboxResult = when (error) {
            ApiError.Network -> OutboxResult.Retry("NETWORK")
            ApiError.Unauthorized -> OutboxResult.Retry("UNAUTHORIZED")
            is ApiError.RateLimited -> OutboxResult.Retry("TOO_MANY_REQUESTS")
            is ApiError.Unexpected -> {
                val status = error.status
                val code = error.code ?: status?.let { "HTTP_$it" } ?: "UNEXPECTED"
                if (status != null && (status == 408 || status == 429 || status >= 500)) OutboxResult.Retry(code) else OutboxResult.Failed(code)
            }
            is ApiError.Validation -> OutboxResult.Failed("VALIDATION_FAILED")
            ApiError.AppUpdateRequired -> OutboxResult.Failed("APP_UPDATE_REQUIRED")
            ApiError.EmailAlreadyExists -> OutboxResult.Failed("EMAIL_ALREADY_EXISTS")
            ApiError.Storage -> OutboxResult.Failed("STORAGE")
        }
    }
}

/** Files waiting in the outbox (photos), in app-private storage. Deleted when sent, discarded or signed out. */
class OutboxFiles(private val dir: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    suspend fun write(key: String, bytes: ByteArray): String = withContext(io) {
        dir.mkdirs()
        File(dir, "$key.jpg").also { it.writeBytes(bytes) }.absolutePath
    }

    /** The file's bytes, or null when it is gone (deleted from the device, or by a sign-out). */
    suspend fun read(path: String): ByteArray? = withContext(io) { File(path).takeIf { it.exists() }?.readBytes() }

    suspend fun delete(path: String) = withContext(io) { File(path).delete() }

    fun clear() = dir.deleteRecursively()
}
