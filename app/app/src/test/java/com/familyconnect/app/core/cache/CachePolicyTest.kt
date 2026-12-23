package com.familyconnect.app.core.cache

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {
    private val clock = MutableClock()
    private val policy = CachePolicy(clock)
    private fun fetchedAt(ms: Long) = SyncMetadataEntity("key", "family-1", ms)

    @Test fun freshOnlyWithinTtl() {
        assertFalse(policy.isFresh(null, 1_000))
        assertFalse(policy.isFresh(fetchedAt(-1), Long.MAX_VALUE))
        assertTrue(policy.isFresh(fetchedAt(clock.nowMs), 1_000))
        assertTrue(policy.isFresh(fetchedAt(clock.nowMs - 999), 1_000))
        assertFalse(policy.isFresh(fetchedAt(clock.nowMs - 1_000), 1_000))
        assertFalse(policy.isFresh(fetchedAt(clock.nowMs + 5), 1_000))
    }

    @Test fun freshCacheAnswersWithoutTheServer() = runTest {
        val run = Run(ApiResult.Success("server"))
        assertEquals(ApiResult.Success("cached"), run.go(fetchedAt(clock.nowMs)))
        assertEquals(0, run.fetches)
        assertEquals(emptyList<String>(), run.saved)
    }

    @Test fun staleOrMissingCacheFetchesAndSaves() = runTest {
        for (metadata in listOf(null, fetchedAt(clock.nowMs - 10_000))) {
            val run = Run(ApiResult.Success("server"))
            assertEquals(ApiResult.Success("server"), run.go(metadata))
            assertEquals(1, run.fetches)
            assertEquals(listOf("server"), run.saved)
            assertEquals(0, run.purges)
        }
    }

    @Test fun offlineOrServerFaultFallsBackToCacheWhenThereIsOne() = runTest {
        for (error in listOf(ApiError.Network, ApiError.Unexpected(503, null), ApiError.Unexpected(null, null))) {
            val stale = Run(ApiResult.Failure(error))
            assertEquals(ApiResult.Success("cached"), stale.go(fetchedAt(clock.nowMs - 10_000)))
            assertEquals(0, stale.purges)
            val never = Run(ApiResult.Failure(error))
            assertEquals(ApiResult.Failure(error), never.go(null))
        }
    }

    @Test fun updateRequiredFallsBackToStaleCacheWhenThereIsOne() = runTest {
        val stale = Run(ApiResult.Failure(ApiError.AppUpdateRequired))
        assertEquals(ApiResult.Success("cached"), stale.go(fetchedAt(clock.nowMs - 10_000)))
        assertEquals(0, stale.purges)
        val never = Run(ApiResult.Failure(ApiError.AppUpdateRequired))
        assertEquals(ApiResult.Failure(ApiError.AppUpdateRequired), never.go(null))
    }

    @Test fun notFoundPurgesAndReturnsTheFailure() = runTest {
        val run = Run(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")))
        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), run.go(fetchedAt(clock.nowMs - 10_000)))
        assertEquals(1, run.purges)
        assertEquals(emptyList<String>(), run.saved)
    }

    @Test fun notFoundWithoutApiCodeKeepsTheCache() = runTest {
        val stale = Run(ApiResult.Failure(ApiError.Unexpected(404, null)))
        assertEquals(ApiResult.Success("cached"), stale.go(fetchedAt(clock.nowMs - 10_000)))
        assertEquals(0, stale.purges)
        val never = Run(ApiResult.Failure(ApiError.Unexpected(404, null)))
        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, null)), never.go(null))
        assertEquals(0, never.purges)
    }

    @Test fun unauthorizedOrForbiddenNeitherPurgesNorServesCache() = runTest {
        for (error in listOf(ApiError.Unauthorized, ApiError.Unexpected(403, null))) {
            val run = Run(ApiResult.Failure(error))
            assertEquals(ApiResult.Failure(error), run.go(fetchedAt(clock.nowMs - 10_000)))
            assertEquals(0, run.purges)
        }
    }

    @Test fun slowServerWithStaleCacheShowsTheCacheAfterTheTimeout() = runTest {
        val run = Run(ApiResult.Success("server"), delayMs = CachePolicy.STALE_FETCH_TIMEOUT_MS + 1)
        assertEquals(ApiResult.Success("cached"), run.go(fetchedAt(clock.nowMs - 10_000)))
        assertEquals(emptyList<String>(), run.saved)
    }

    @Test fun slowServerWithNothingCachedIsWaitedFor() = runTest {
        val run = Run(ApiResult.Success("server"), delayMs = CachePolicy.STALE_FETCH_TIMEOUT_MS * 3)
        assertEquals(ApiResult.Success("server"), run.go(null))
    }

    @Test fun explicitRefreshSkipsTtlAndWaitsForTheServer() = runTest {
        val run = Run(ApiResult.Success("server"), delayMs = CachePolicy.STALE_FETCH_TIMEOUT_MS * 3)
        assertEquals(ApiResult.Success("server"), run.go(fetchedAt(clock.nowMs), refresh = true))
        assertEquals(1, run.fetches)
        assertEquals(listOf("server"), run.saved)
    }

    @Test fun responseOfARequestStartedBeforeAPurgeIsNotSaved() = runTest {
        val gate = CompletableDeferred<Unit>()
        val run = Run(ApiResult.Success("server"), gate = gate)
        val pending = async { run.go(null) }
        runCurrent()
        policy.purge {}
        gate.complete(Unit)

        assertEquals(ApiResult.Success("server"), pending.await())
        assertEquals(emptyList<String>(), run.saved)

        val after = Run(ApiResult.Success("server"))
        after.go(null)
        assertEquals(listOf("server"), after.saved)
    }

    @Test fun anOldRequestCannotPurgeTheCurrentEpoch() = runTest {
        val endedEpoch = policy.epoch()
        assertTrue(policy.purge {})
        var deleted = false
        assertFalse(policy.purge(endedEpoch) { deleted = true })
        assertFalse(deleted)
        assertTrue(policy.purge(policy.epoch()) { deleted = true })
        assertTrue(deleted)
    }

    private inner class Run(
        private val result: ApiResult<String>,
        private val delayMs: Long = 0,
        private val gate: CompletableDeferred<Unit>? = null,
    ) {
        var fetches = 0
        var purges = 0
        val saved = mutableListOf<String>()

        suspend fun go(metadata: SyncMetadataEntity?, refresh: Boolean = false) = policy.cacheFirst(
            metadata = metadata,
            ttlMs = 1_000,
            refresh = refresh,
            cached = { "cached" },
            fetch = {
                fetches++
                gate?.await()
                delay(delayMs)
                result
            },
            save = { saved += it },
            purge = { purges++ },
        )
    }
}
