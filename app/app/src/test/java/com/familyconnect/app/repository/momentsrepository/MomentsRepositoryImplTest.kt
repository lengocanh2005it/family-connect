package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.moments.CommentPageDto
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.MutableClock
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionType
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsRepositoryImplTest {
    @Test
    fun refreshMapsContractFields() = runTest {
        val service = FakeMomentsService(
            mapOf(
                null to MomentPageDto(
                    listOf(
                        momentDto("a", placeName = "Da Lat", lat = 11.9, lon = 108.4, commentCount = 3, reactionCounts = mapOf("LIKE" to 2, "unknown" to 9)),
                        momentDto("b", lat = 10.0, lon = 106.0),
                        momentDto("c"),
                    ),
                    nextCursor = null,
                ),
            ),
        )
        val repository = momentsRepository(service)

        assertEquals(ApiResult.Success(Unit), repository.refresh("family-1"))

        val (a, b, c) = repository.moments.value
        assertEquals("Minh", a.authorName)
        assertEquals(MomentPlace("Da Lat", 11.9, 108.4), a.place)
        assertEquals(listOf("a-media-a", "a-media-b"), a.mediaIds)
        assertEquals(3, a.commentCount)
        assertEquals(2, a.reactions.counts[ReactionType.LIKE])
        assertEquals(2, a.reactions.total)
        assertEquals(MomentPlace("Pinned place", 10.0, 106.0), b.place)
        assertNull(c.place)
        assertEquals(listOf("family-1" to null), service.calls)
    }

    @Test
    fun loadMoreFollowsCursorUntilLastPage() = runTest {
        val service = FakeMomentsService(
            mapOf(
                null to MomentPageDto(listOf(momentDto("new")), nextCursor = "c1"),
                "c1" to MomentPageDto(listOf(momentDto("new"), momentDto("old")), nextCursor = null),
            ),
        )
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        assertTrue(repository.hasMore)

        repository.loadMore()

        assertEquals(listOf("new", "old"), repository.moments.value.map { it.id })
        assertFalse(repository.hasMore)
        repository.loadMore()
        assertEquals(listOf("family-1" to null, "family-1" to "c1"), service.calls)
    }

    @Test
    fun failedRefreshOfAnotherFamilyClearsFeed() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.status = 404

        val result = repository.refresh("family-2")

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), result)
        assertTrue(repository.moments.value.isEmpty())
    }

    @Test
    fun refreshLoadsMyProfileId() = runTest {
        val profiles = FakeProfileService()
        val repository = momentsRepository(profiles = profiles)

        repository.refresh("family-1")
        repository.refresh("family-1")

        assertEquals(ME, repository.myProfileId.value)
        assertEquals(1, profiles.calls)
    }

    @Test
    fun failedProfileLookupKeepsFeedAndHidesOwnership() = runTest {
        val repository = momentsRepository(profiles = FakeProfileService(status = 500))

        assertEquals(ApiResult.Success(Unit), repository.refresh("family-1"))

        assertNull(repository.myProfileId.value)
        assertEquals(1, repository.moments.value.size)
    }

    @Test
    fun anotherFamilyLooksUpTheProfileAgain() = runTest {
        val profiles = FakeProfileService()
        val repository = momentsRepository(profiles = profiles)
        repository.refresh("family-1")
        profiles.id = OTHER

        repository.refresh("family-2")

        assertEquals(OTHER, repository.myProfileId.value)
    }

    @Test
    fun updateSendsCaptionAndClearsPlaceWithExplicitNulls() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a", placeName = "Da Lat", lat = 11.9, lon = 108.4)), nextCursor = null)))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        repository.setReaction("a", ReactionType.LIKE)

        val result = repository.updateMoment("a", MomentEdit(caption = "  New caption  ", clearPlace = true))

        val (id, body) = service.updates.single()
        assertEquals("a", id)
        assertEquals("New caption", body.text("caption"))
        assertEquals(JsonNull, body["placeName"])
        assertEquals(JsonNull, body["lat"])
        assertEquals(JsonNull, body["lon"])
        assertTrue(result is ApiResult.Success)
        val moment = repository.moments.value.single()
        assertEquals("New caption", moment.caption)
        assertNull(moment.place)
        assertEquals("a local like survives the edit", ReactionType.LIKE, moment.reactions.myReaction)
    }

    @Test
    fun reactionFailureRollsBackTheOptimisticChange() = runTest {
        val service = FakeMomentsService(
            mapOf(
                null to MomentPageDto(
                    listOf(momentDto("a", reactionCounts = mapOf("LIKE" to 2))),
                    nextCursor = null,
                )
            )
        )
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.reactionStatus = 500

        val result = repository.setReaction("a", ReactionType.LOVE)

        assertTrue(result is ApiResult.Failure)
        val reactions = repository.moments.value.single().reactions
        assertEquals(null, reactions.myReaction)
        assertEquals(2, reactions.counts[ReactionType.LIKE])
        assertEquals(2, reactions.total)
    }

    @Test
    fun reactionChangeUsesTheServerSummaryOnSuccess() = runTest {
        val service = FakeMomentsService(
            mapOf(
                null to MomentPageDto(
                    listOf(momentDto("a", reactionCounts = mapOf("LIKE" to 2))),
                    nextCursor = null,
                )
            )
        )
        val repository = momentsRepository(service)
        repository.refresh("family-1")

        val result = repository.setReaction("a", ReactionType.LOVE)

        assertTrue(result is ApiResult.Success)
        assertEquals(listOf("a" to "LOVE"), service.reactionCalls)
        val reactions = repository.moments.value.single().reactions
        assertEquals(ReactionType.LOVE, reactions.myReaction)
        assertEquals(1, reactions.counts[ReactionType.LOVE])
    }

    @Test
    fun tapDuringInFlightReactionIsDropped() = runTest {
        val service = FakeMomentsService()
        service.reactionGate = CompletableDeferred()
        val repository = momentsRepository(service)
        repository.refresh("family-1")

        val first = async { repository.setReaction("moment-1", ReactionType.LOVE) }
        runCurrent()
        val second = async { repository.setReaction("moment-1", ReactionType.HAHA) }
        runCurrent()
        service.reactionGate?.complete(Unit)
        first.await()
        second.await()

        assertEquals(listOf("moment-1" to "LOVE"), service.reactionCalls)
        assertEquals(
            ReactionType.LOVE,
            repository.moments.value.single().reactions.myReaction,
        )
    }

    @Test
    fun blankCaptionIsSentAsNullAndPlaceIsLeftAlone() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        repository.refresh("family-1")

        repository.updateMoment("moment-1", MomentEdit(caption = "   "))

        val body = service.updates.single().second
        assertEquals(JsonNull, body["caption"])
        assertEquals(setOf("caption"), body.keys)
    }

    @Test
    fun deleteRemovesTheMoment() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a"), momentDto("b")), nextCursor = null)))
        val repository = momentsRepository(service)
        repository.refresh("family-1")

        assertEquals(ApiResult.Success(Unit), repository.deleteMoment("a"))

        assertEquals(listOf("b"), repository.moments.value.map { it.id })
        assertEquals(listOf("a"), service.deletedMoments)
    }

    @Test
    fun forbiddenDeleteKeepsTheMoment() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.deleteStatus = 403

        assertEquals(ApiResult.Failure(ApiError.Unexpected(403, null)), repository.deleteMoment("moment-1"))
        assertEquals(1, repository.moments.value.size)
    }

    @Test
    fun notFoundDropsTheMomentFromTheFeed() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.commentsStatus = 404

        repository.loadComments("moment-1")

        assertTrue(repository.moments.value.isEmpty())
    }

    @Test
    fun commentsAreMappedAndFollowTheCursor() = runTest {
        val service = FakeMomentsService(
            commentPages = mapOf(
                null to CommentPageDto(listOf(commentDto("c1", authorId = OTHER)), nextCursor = "k1"),
                "k1" to CommentPageDto(listOf(commentDto("c2", updatedAt = "2026-12-02T09:00:00Z"))),
            ),
        )
        val repository = momentsRepository(service)

        val first = (repository.loadComments("moment-1") as ApiResult.Success).value
        val second = (repository.loadComments("moment-1", first.nextCursor) as ApiResult.Success).value

        assertEquals("Lan", first.items.single().authorName)
        assertEquals(OTHER, first.items.single().authorId)
        assertFalse(first.items.single().isEdited)
        assertTrue(second.items.single().isEdited)
        assertNull(second.nextCursor)
        assertEquals(listOf("moment-1" to null, "moment-1" to "k1"), service.commentCalls)
    }

    @Test
    fun addAndDeleteCommentKeepTheCountInStep() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("moment-1", commentCount = 1)), nextCursor = null)))
        val repository = momentsRepository(service)
        repository.refresh("family-1")

        val added = repository.addComment("moment-1", "  hi  ")
        assertEquals("hi", (added as ApiResult.Success).value.text)
        assertEquals(listOf("moment-1" to "hi"), service.addedComments)
        assertEquals(2, repository.moments.value.single().commentCount)

        repository.deleteComment("moment-1", added.value.id)
        repository.deleteComment("moment-1", "c-x")
        repository.deleteComment("moment-1", "c-y")
        assertEquals("never below zero", 0, repository.moments.value.single().commentCount)
    }

    @Test
    fun failedCommentWriteLeavesTheCount() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("moment-1", commentCount = 1)), nextCursor = null)))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.addStatus = 500
        service.deleteCommentStatus = 403

        repository.addComment("moment-1", "hi")
        repository.deleteComment("moment-1", "c1")

        assertEquals(1, repository.moments.value.single().commentCount)
    }
    @Test
    fun clearingTheSessionRemovesFeedOwnershipAndPagination() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a")), "next")))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        repository.clear()
        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
        assertFalse(repository.hasMore)
        repository.loadMore()
        assertEquals(1, service.calls.size)
    }

    @Test
    fun responseFromThePreviousSessionCannotRepopulateTheFeed() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        service.listGate = gate
        val refresh = async { repository.refresh("family-1") }
        kotlinx.coroutines.yield()
        repository.clear()
        gate.complete(Unit)
        refresh.join()
        assertTrue(refresh.isCancelled)
        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
    }

    @Test
    fun restoreFindsAnOlderMomentWithoutReplacingTheFeedOrCursor() = runTest {
        val service = FakeMomentsService(mapOf(
            null to MomentPageDto(listOf(momentDto("new")), "next"),
            "next" to MomentPageDto(listOf(momentDto("old")), nextCursor = null),
        ))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        assertEquals(ApiResult.Success(Unit), repository.restoreMoment("old", "family-1"))
        assertEquals(listOf("new", "old"), repository.moments.value.map { it.id })
        assertTrue(repository.hasMore)
        assertEquals(ME, repository.myProfileId.value)
    }

    @Test
    fun failedRestorationPreservesTheNetworkError() = runTest {
        val service = FakeMomentsService().apply { status = 503 }
        val repository = momentsRepository(service)
        assertEquals(ApiResult.Failure(ApiError.Unexpected(503, null)), repository.restoreMoment("m1", "family-1"))
        assertTrue(repository.moments.value.isEmpty())
    }

    @Test
    fun revokedFamilyRefreshClearsPostsOwnershipAndPagination() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a")), "next")))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.status = 404

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), repository.refresh("family-1"))

        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
        assertFalse(repository.hasMore)
    }

    @Test
    fun revokedFamilyPaginationClearsPostsOwnershipAndPagination() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a")), "next")))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.status = 404

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), repository.loadMore())

        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
        assertFalse(repository.hasMore)
    }

    @Test
    fun transientRefreshFailureKeepsTheCurrentFamilyCache() = runTest {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a")), "next")))
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        service.status = 503

        assertEquals(ApiResult.Failure(ApiError.Unexpected(503, null)), repository.refresh("family-1"))

        assertEquals(listOf("a"), repository.moments.value.map { it.id })
        assertEquals(ME, repository.myProfileId.value)
        assertTrue(repository.hasMore)
    }

    @Test
    fun cachedFeedIsShownOfflineAfterRestart() = runTest {
        val dao = FakeCacheDao()
        val clock = MutableClock()
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("a", placeName = "Da Lat", lat = 11.9, lon = 108.4, reactionCounts = mapOf("LIKE" to 2))), null)))
        val online = momentsRepository(service, dao = dao, policy = CachePolicy(clock))
        online.refresh("family-1")
        val shown = online.moments.value

        clock.nowMs += 60 * 60_000L
        val offline = FakeMomentsService().apply { offline = true }
        val restarted = momentsRepository(offline, FakeProfileService(status = 503), dao = dao, policy = CachePolicy(clock))

        assertEquals(ApiResult.Failure(ApiError.Network), restarted.refresh("family-1"))
        assertEquals(shown, restarted.moments.value)
        assertEquals(ME, restarted.myProfileId.value)
    }

    @Test
    fun freshCachedFeedSkipsTheServerButPullToRefreshAsks() = runTest {
        val dao = FakeCacheDao()
        val clock = MutableClock()
        momentsRepository(FakeMomentsService(), dao = dao, policy = CachePolicy(clock)).refresh("family-1")

        clock.nowMs += CachePolicy.MOMENTS_TTL_MS - 1
        val service = FakeMomentsService()
        val reopened = momentsRepository(service, dao = dao, policy = CachePolicy(clock))
        assertEquals(ApiResult.Success(Unit), reopened.refresh("family-1"))
        assertEquals(listOf("moment-1"), reopened.moments.value.map { it.id })
        assertTrue(service.calls.isEmpty())

        reopened.refresh("family-1")
        assertEquals(listOf("family-1" to null), service.calls)
    }

    @Test
    fun editedCaptionSurvivesARestartWithinTheTtl() = runTest {
        val dao = FakeCacheDao()
        val clock = MutableClock()
        val service = FakeMomentsService()
        val repository = momentsRepository(service, dao = dao, policy = CachePolicy(clock))
        repository.refresh("family-1")
        repository.updateMoment("moment-1", MomentEdit(caption = "New caption", clearPlace = false))
        val edited = repository.moments.value.single().caption
        assertEquals("New caption", edited)

        val reopened = momentsRepository(FakeMomentsService(), dao = dao, policy = CachePolicy(clock))
        reopened.refresh("family-1")
        assertEquals(edited, reopened.moments.value.single().caption)
    }

    @Test
    fun notFoundPurgesTheCachedFeed() = runTest {
        val dao = FakeCacheDao()
        val service = FakeMomentsService()
        val repository = momentsRepository(service, dao = dao)
        repository.refresh("family-1")
        assertEquals(1, dao.moments("family-1").size)

        service.status = 404
        repository.refresh("family-1")

        assertTrue(repository.moments.value.isEmpty())
        assertTrue(dao.moments("family-1").isEmpty())
        assertNull(dao.metadata(CacheKeys.moments("family-1")))
    }

    @Test
    fun notFoundWhileRestoringAMomentPurgesTheFamily() = runTest {
        val dao = FakeCacheDao()
        val service = FakeMomentsService()
        momentsRepository(service, dao = dao).refresh("family-1")
        service.status = 404

        val restarted = momentsRepository(service, dao = dao)
        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), restarted.restoreMoment("gone", "family-1"))
        assertTrue(dao.moments("family-1").isEmpty())
    }

    @Test
    fun feedAnsweredAfterAPurgeIsNotCached() = runTest {
        val dao = FakeCacheDao()
        val policy = CachePolicy(MutableClock())
        val service = FakeMomentsService().apply { listGate = CompletableDeferred() }
        val repository = momentsRepository(service, dao = dao, policy = policy)

        val loading = async { repository.refresh("family-1") }
        runCurrent()
        policy.purge {}
        service.listGate!!.complete(Unit)
        loading.await()

        assertTrue(dao.moments("family-1").isEmpty())
        assertNull(dao.metadata(CacheKeys.moments("family-1")))
    }
    @Test
    fun feedWaitingBehindAPurgeIsNotShownAfterIt() = runTest {
        val policy = CachePolicy(MutableClock())
        val repository = momentsRepository(FakeMomentsService(), dao = FakeCacheDao(), policy = policy)
        val purgeGate = CompletableDeferred<Unit>()
        val purge = async { policy.purge { purgeGate.await(); repository.clear() } }
        runCurrent()
        val loading = async { repository.refresh("family-1") }
        runCurrent()
        purgeGate.complete(Unit)
        purge.await()
        loading.join()

        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
    }
    @Test
    fun cachedFeedReadJustBeforeAPurgeIsNotShown() = runTest {
        val dao = GatedMomentsDao()
        momentsRepository(FakeMomentsService(), dao = dao).refresh("family-1")
        val repository = momentsRepository(FakeMomentsService(), dao = dao)
        dao.gate = CompletableDeferred()

        val loading = async { repository.refresh("family-1") }
        runCurrent()
        repository.clear()
        dao.gate!!.complete(Unit)
        loading.join()

        assertTrue(repository.moments.value.isEmpty())
    }

    private class GatedMomentsDao : FakeCacheDao() {
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun moments(familyId: String) = super.moments(familyId).also { gate?.await() }
    }
    @Test
    fun notFoundWhileRestoringClearsMomentsRestoredBefore() = runTest {
        val service = FakeMomentsService()
        val repository = momentsRepository(service)
        assertEquals(ApiResult.Success(Unit), repository.restoreMoment("moment-1", "family-1"))
        assertEquals(listOf("moment-1"), repository.moments.value.map { it.id })

        service.status = 404
        repository.restoreMoment("other", "family-1")

        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
    }
}
