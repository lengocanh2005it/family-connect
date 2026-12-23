package com.familyconnect.app.core.cache

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
internal class CachePolicy @Inject constructor(private val clock: Clock) {
    private val lock = Mutex()
    @Volatile private var epoch = 0L

    fun now(): Long = clock.millis()

    fun epoch(): Long = epoch

    suspend fun writeIfCurrent(startEpoch: Long, write: suspend () -> Unit): Boolean = lock.withLock {
        if (epoch != startEpoch) return@withLock false
        write()
        true
    }

    suspend fun purge(expectedEpoch: Long? = null, block: suspend () -> Unit): Boolean = lock.withLock {
        if (expectedEpoch != null && epoch != expectedEpoch) return@withLock false
        epoch++
        block()
        true
    }

    fun isFresh(metadata: SyncMetadataEntity?, ttlMs: Long): Boolean {
        if (metadata == null || metadata.lastFetchedAtEpochMs < 0) return false
        val age = clock.millis() - metadata.lastFetchedAtEpochMs
        return age in 0 until ttlMs
    }

    suspend fun <T> cacheFirst(
        metadata: SyncMetadataEntity?,
        ttlMs: Long,
        refresh: Boolean = false,
        fallbackToCache: Boolean = true,
        cached: suspend () -> T,
        fetch: suspend () -> ApiResult<T>,
        save: suspend (T) -> Unit,
        purge: suspend () -> Unit,
    ): ApiResult<T> {
        if (!refresh && isFresh(metadata, ttlMs)) return ApiResult.Success(cached())
        val startEpoch = epoch
        val result = if (metadata == null || refresh || !fallbackToCache) {
            fetch()
        } else {
            withTimeoutOrNull(STALE_FETCH_TIMEOUT_MS) { fetch() } ?: return ApiResult.Success(cached())
        }
        when {
            result is ApiResult.Success -> writeIfCurrent(startEpoch) { save(result.value) }
            result.isNotFound -> purge()
            fallbackToCache && metadata != null && result.isTransient -> return ApiResult.Success(cached())
        }
        return result
    }

    companion object {
        const val STALE_FETCH_TIMEOUT_MS = 3_000L
        const val FAMILIES_TTL_MS = 5 * 60_000L
        const val MEMBERS_TTL_MS = 5 * 60_000L
        const val CONVERSATION_TTL_MS = 5 * 60_000L
        const val MESSAGES_TTL_MS = 60_000L
        const val MOMENTS_TTL_MS = 2 * 60_000L
    }
}

internal val ApiResult<*>.isNotFound: Boolean
    get() = this is ApiResult.Failure && (error as? ApiError.Unexpected)?.let { it.status == 404 && it.code != null } == true

internal val ApiResult<*>.isTransient: Boolean
    get() = this is ApiResult.Failure &&
        (error == ApiError.Network || error == ApiError.AppUpdateRequired ||
            (error as? ApiError.Unexpected)?.let { it.status == null || it.status >= 500 || (it.status == 404 && it.code == null) } == true)
