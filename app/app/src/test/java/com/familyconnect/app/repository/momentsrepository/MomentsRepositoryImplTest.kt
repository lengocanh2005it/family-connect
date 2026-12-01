package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.core.database.CachedProfileEntity
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.testing.FAMILY
import com.familyconnect.app.testing.FakeChatRepository
import com.familyconnect.app.testing.MutableClock
import com.familyconnect.app.testing.NOT_FOUND
import com.familyconnect.app.testing.comment
import com.familyconnect.app.testing.inMemoryDatabase
import com.familyconnect.app.testing.moment
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Duration
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The moments cache in a real (in-memory) Room database (#38). */
@RunWith(RobolectricTestRunner::class)
class MomentsRepositoryImplTest {
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val api = mockk<MomentsApi>()
    private val repository = MomentsRepositoryImpl(api, mockk(), FakeChatRepository(), db.cacheDao(), NetworkModule.json(), clock)

    @After fun closeDb() = db.close()

    private fun page(vararg ids: String, next: String? = null) = ApiResult.Success(MomentFeedPage(ids.map { moment(it) }, next))

    private suspend fun cachedIds() = repository.cachedFeed(FAMILY)?.page?.items?.map { it.id }

    @Test fun feedPagesAreCachedInOrderWithTheNextCursorAndTheirAge() = runTest {
        assertNull("never fetched", repository.cachedFeed(FAMILY))
        coEvery { api.feed(FAMILY, null, any()) } returns page("m3", "m2", next = "k1")
        coEvery { api.feed(FAMILY, "k1", any()) } returns page("m2", "m1")
        val fetchedAt = clock.now

        repository.feed(FAMILY, null)
        clock.now = clock.now.plus(Duration.ofMinutes(5))
        repository.feed(FAMILY, "k1")

        val saved = repository.cachedFeed(FAMILY)!!
        assertEquals(listOf("m3", "m2", "m1"), saved.page.items.map { it.id })
        assertNull("the last page was cached", saved.page.nextCursor)
        assertEquals("an older page keeps the feed's age", fetchedAt, saved.savedAt)
    }

    @Test fun aRefreshReplacesTheFeedAndDropsOlderMomentsWithTheirComments() = runTest {
        coEvery { api.feed(FAMILY, null, any()) } returns page("m2", "m1", next = "k1")
        coEvery { api.comments("m1", null, any()) } returns ApiResult.Success(CommentPage(listOf(comment("c1", momentId = "m1")), null))
        repository.feed(FAMILY, null)
        repository.comments("m1", null)

        coEvery { api.feed(FAMILY, null, any()) } returns page("m3", "m2", next = "k2")
        repository.feed(FAMILY, null)

        assertEquals(listOf("m3", "m2"), cachedIds())
        assertEquals("k2", repository.cachedFeed(FAMILY)!!.page.nextCursor)
        assertNull(repository.cachedMoment("m1"))
        assertEquals(emptyList<Any>(), db.cacheDao().comments("m1"))
    }

    @Test fun aMomentAndItsCommentsAreCachedAndFollowCommentAndReactionWrites() = runTest {
        coEvery { api.moment("m1") } returns ApiResult.Success(moment("m1"))
        coEvery { api.comments("m1", null, any()) } returns ApiResult.Success(CommentPage(listOf(comment("c1", momentId = "m1")), "k1"))
        coEvery { api.addComment("m1", any()) } returns ApiResult.Success(comment("c2", momentId = "m1"))
        coEvery { api.deleteComment("m1", "c1") } returns ApiResult.Success(Unit)
        val reacted = ReactionSummary.NONE.toggled(ReactionType.LOVE)
        coEvery { api.setReaction("m1", ReactionType.LOVE) } returns ApiResult.Success(reacted)

        repository.moment("m1")
        repository.comments("m1", null)
        repository.addComment("m1", "req-1", "comment c2")
        repository.deleteComment("m1", "c1")
        repository.setReaction("m1", ReactionType.LOVE)

        val saved = repository.cachedMoment("m1")!!
        assertEquals(listOf("c2"), saved.comments.items.map { it.id })
        assertEquals("k1", saved.comments.nextCursor)
        assertEquals(reacted, saved.moment.reactions)
        assertEquals(clock.now, saved.savedAt)
        assertNull("opened in detail only, not part of the feed", cachedIds())
    }

    @Test fun offlineReadsLeaveTheCacheAlone() = runTest {
        coEvery { api.feed(FAMILY, null, any()) } returns page("m1")
        repository.feed(FAMILY, null)
        coEvery { api.feed(FAMILY, null, any()) } returns ApiResult.Failure(ApiError.Network)

        repository.feed(FAMILY, null)

        assertEquals(listOf("m1"), cachedIds())
    }

    @Test fun a404OnTheFeedDropsEveryCachedMomentOfThatFamily() = runTest {
        coEvery { api.feed(FAMILY, null, any()) } returns page("m1")
        coEvery { api.comments("m1", null, any()) } returns ApiResult.Success(CommentPage(listOf(comment("c1", momentId = "m1")), null))
        repository.feed(FAMILY, null)
        repository.comments("m1", null)
        coEvery { api.feed(FAMILY, null, any()) } returns NOT_FOUND

        repository.feed(FAMILY, null)

        assertNull(repository.cachedFeed(FAMILY))
        assertNull(repository.cachedMoment("m1"))
        assertEquals(emptyList<Any>(), db.cacheDao().comments("m1"))
    }

    @Test fun a404OnOneMomentDropsOnlyThatMoment() = runTest {
        coEvery { api.feed(FAMILY, null, any()) } returns page("m2", "m1")
        coEvery { api.moment("m1") } returns NOT_FOUND
        repository.feed(FAMILY, null)

        repository.moment("m1")

        assertEquals(listOf("m2"), cachedIds())
    }

    @Test fun leavingTheFamilyAndSigningOutBothClearTheMoments() = runTest {
        coEvery { api.feed(FAMILY, null, any()) } returns page("m1")
        repository.feed(FAMILY, null)
        db.cacheDao().forgetFamily(FAMILY)
        assertNull("member kicked (Section 8)", repository.cachedFeed(FAMILY))

        repository.feed(FAMILY, null)
        db.cacheDao().saveProfile(CachedProfileEntity(userId = "me"))
        db.clearAllTables() // what CachePurge runs on sign-out
        assertNull(repository.cachedFeed(FAMILY))
        assertNull(repository.cachedMoment("m1"))
    }
}
