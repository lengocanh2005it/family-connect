package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import com.familyconnect.app.dto.ShareDto
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareSessionRepositoryImplTest {
    private val now = Instant.parse("2026-11-28T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val api = FakeShareApi()
    private val store = MemoryStore()
    private val fix = LocationFix(10.0, 106.0, 12.0, now)
    private val command = StartShareCommand("family-1", now.plusSeconds(1800), "cmd-1", listOf("u2"))

    /** A new instance over the same [store] is what the app sees after the process is recreated. */
    private fun repository() = ShareSessionRepositoryImpl(api, FixedFix(fix), store, clock)

    @Test fun startedShareIsRestoredAfterTheProcessIsRecreated() = runTest {
        val started = (repository().start(command) as ApiResult.Success).value
        assertEquals(ActiveShare("share-1", "family-1", now.plusSeconds(1800), listOf("u2")), started)

        val recreated = repository()
        assertNull(recreated.activeShare.value)
        recreated.restore()
        assertEquals(started, recreated.activeShare.value)
    }

    @Test fun expiredShareIsDroppedOnRestore() = runTest {
        store.share = ActiveShare("share-old", "family-1", now)
        val repository = repository()
        repository.restore()
        assertNull(repository.activeShare.value)
        assertNull(store.share)
    }

    @Test fun signOutStopsTheShareThenClearsIt() = runTest {
        repository().start(command)
        val recreated = repository()
        recreated.stopForSignOut()
        assertEquals(listOf("share-1"), api.stopped)
        assertNull(recreated.activeShare.value)
        assertNull(store.share)
    }

    @Test fun signOutClearsTheShareEvenWhenStopFails() = runTest {
        val repository = repository()
        repository.start(command)
        api.stopResult = ApiResult.Failure(ApiError.Network)
        repository.stopForSignOut()
        assertEquals(1, api.stopped.size)
        assertNull(repository.activeShare.value)
        assertNull(store.share)
    }

    @Test fun noSecondShareWhileOneIsActiveEvenAfterRecreation() = runTest {
        repository().start(command)
        val result = repository().start(command.copy(commandId = "cmd-2"))
        assertEquals(ShareSessionRepositoryImpl.SHARE_ALREADY_ACTIVE, ((result as ApiResult.Failure).error as ApiError.Unexpected).code)
        assertEquals(1, api.created.size)
    }

    @Test fun samplesGetNewIdsAndGrowingSeqAndGoneEndsTheShare() = runTest {
        val repository = repository()
        repository.start(command)
        repository.publish(fix)
        repository.publish(fix)
        assertEquals(listOf(0, 1), api.published.map { it.seq })
        assertEquals(2, api.published.map { it.sampleId }.toSet().size)

        api.publishResult = ApiResult.Failure(ApiError.Unexpected(410, "GONE"))
        repository.publish(fix)
        assertNull(repository.activeShare.value)
        assertNull(store.share)
    }

    @Test fun stopEndsTheShareAndAFailedStopKeepsIt() = runTest {
        val repository = repository()
        repository.start(command)
        api.stopResult = ApiResult.Failure(ApiError.Network)
        repository.stop()
        assertEquals("share-1", repository.activeShare.value?.id)

        api.stopResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        assertEquals(ApiResult.Success(Unit), repository.stop())
        assertNull(repository.activeShare.value)
        assertNull(store.share)
    }

    private class FakeShareApi : ShareApi {
        val created = mutableListOf<CreateShareRequest>()
        val published = mutableListOf<PublishLocationRequest>()
        val stopped = mutableListOf<String>()
        var publishResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var stopResult: ApiResult<Unit> = ApiResult.Success(Unit)

        override suspend fun create(request: CreateShareRequest): ApiResult<ShareDto> {
            created += request
            return ApiResult.Success(
                ShareDto(
                    id = "share-${created.size}",
                    familyId = request.familyId,
                    ownerUserId = "u1",
                    state = "ACTIVE",
                    visibilityMode = if (request.recipients == null) "FAMILY" else "RECIPIENTS",
                    startedAt = "2026-11-28T10:00:00Z",
                    expiresAt = request.expiry,
                    recipients = request.recipients ?: emptyList(),
                ),
            )
        }

        override suspend fun publish(shareId: String, request: PublishLocationRequest): ApiResult<Unit> {
            published += request
            return publishResult
        }

        override suspend fun stop(shareId: String): ApiResult<Unit> {
            stopped += shareId
            return stopResult
        }
    }

    private class MemoryStore : ActiveShareStore {
        var share: ActiveShare? = null
        override suspend fun read() = share
        override suspend fun write(share: ActiveShare) { this.share = share }
        override suspend fun clear() { share = null }
    }

    private class FixedFix(private val fix: LocationFix) : LocationFixSource {
        override suspend fun currentFix() = fix
    }
}
