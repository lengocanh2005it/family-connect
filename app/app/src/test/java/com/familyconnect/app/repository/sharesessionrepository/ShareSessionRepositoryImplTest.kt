package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.testing.FakeProfileSource
import com.familyconnect.app.testing.FakeShareApi
import com.familyconnect.app.testing.FixedFixSource
import com.familyconnect.app.testing.MemoryActiveShareStore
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
    private val store = MemoryActiveShareStore()
    private val profiles = FakeProfileSource()
    private val fix = LocationFix(10.0, 106.0, 12.0, now)
    private val command = StartShareCommand("family-1", now.plusSeconds(1800), "cmd-1", listOf("u2"))

    /** A new instance over the same [store] is what the app sees after the process is recreated. */
    private fun repository() = ShareSessionRepositoryImpl(api, FixedFixSource(fix), store, profiles, clock)

    @Test fun startedShareIsRestoredAfterTheProcessIsRecreated() = runTest {
        val started = (repository().start(command) as ApiResult.Success).value
        assertEquals(ActiveShare("share-1", "u1", "family-1", now.plusSeconds(1800), listOf("u2")), started)

        val recreated = repository()
        assertNull(recreated.activeShare.value)
        recreated.restore()
        assertEquals(started, recreated.activeShare.value)
    }

    @Test fun expiredShareIsDroppedOnRestore() = runTest {
        store.share = ActiveShare("share-old", "u1", "family-1", now)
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

    @Test fun seqCarriesOnAfterTheProcessIsRecreated() = runTest {
        val first = repository()
        first.start(command)
        first.publish(fix)
        first.publish(fix)

        val recreated = repository()
        recreated.restore()
        recreated.publish(fix)
        assertEquals(listOf(0, 1, 2), api.published.map { it.seq })
    }

    @Test fun aNewShareStartsSeqAtZeroAgain() = runTest {
        val repository = repository()
        repository.start(command)
        repository.publish(fix)
        repository.stop()
        repository.start(command.copy(commandId = "cmd-2"))
        repository.publish(fix)
        assertEquals(listOf(0, 0), api.published.map { it.seq })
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

    @Test fun shareSavedByProfileAIsDroppedWithoutStopWhenProfileBSignsIn() = runTest {
        repository().start(command)
        assertEquals("u1", store.share?.ownerUserId)

        profiles.profileId = "u2"
        val recreated = repository()
        recreated.restore()
        assertNull(recreated.activeShare.value)
        assertNull(store.share)
        assertEquals(emptyList<String>(), api.stopped)

        // B's sign-out must not stop A's share either.
        recreated.stopForSignOut()
        assertEquals(emptyList<String>(), api.stopped)
    }

    @Test fun anotherProfileInTheSameProcessNoLongerSeesTheShare() = runTest {
        val repository = repository()
        repository.start(command)
        profiles.profileId = "u2"
        repository.restore()
        assertNull(repository.activeShare.value)
        assertNull(store.share)
        assertEquals(emptyList<String>(), api.stopped)
    }

    @Test fun unverifiedProfileHidesTheShareButKeepsItForTheOwner() = runTest {
        repository().start(command)
        profiles.profileId = null
        val offline = repository()
        offline.restore()
        assertNull(offline.activeShare.value)
        assertEquals("share-1", store.share?.id)

        profiles.profileId = "u1"
        offline.restore()
        assertEquals("share-1", offline.activeShare.value?.id)
    }

    @Test fun stopWhileTheProfileCannotBeVerifiedStillStopsTheShownShare() = runTest {
        val repository = repository()
        repository.start(command)
        profiles.profileId = null // `/v1/me` fails right now (5xx, timeout)

        assertEquals(ApiResult.Success(Unit), repository.stop())
        assertEquals(listOf("share-1"), api.stopped)
        assertNull(repository.activeShare.value)
    }

    @Test fun failedStopWhileTheProfileCannotBeVerifiedIsReportedAndKeepsTheShare() = runTest {
        val repository = repository()
        repository.start(command)
        profiles.profileId = null
        api.stopResult = ApiResult.Failure(ApiError.Network)

        assertEquals(ApiResult.Failure(ApiError.Network), repository.stop())
        assertEquals("share-1", repository.activeShare.value?.id)
    }

    @Test fun signOutWhileTheProfileCannotBeVerifiedStillStopsTheShownShare() = runTest {
        val repository = repository()
        repository.start(command)
        profiles.profileId = null

        repository.stopForSignOut()
        assertEquals(listOf("share-1"), api.stopped)
        assertNull(store.share)
    }
}
