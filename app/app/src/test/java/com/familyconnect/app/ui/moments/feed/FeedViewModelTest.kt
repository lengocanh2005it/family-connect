package com.familyconnect.app.ui.moments.feed

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MomentFeedPage
import com.familyconnect.app.dto.ReactionCounts
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.momentsrepository.SavedFeed
import com.familyconnect.app.testing.FakeMomentsRepository
import com.familyconnect.app.testing.NOT_FOUND
import java.time.Instant
import com.familyconnect.app.testing.OFFLINE
import com.familyconnect.app.testing.moment
import com.familyconnect.app.ui.chat.thread.PhotoLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeMomentsRepository()
    private fun ready(vm: FeedViewModel) = vm.state.value as FeedUiState.Ready

    @Test fun firstLoadEmitsLoadingThenNewestPage() = runTest(dispatcher) {
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m2"), moment("m1")), "c1"))
        val vm = FeedViewModel(repository)
        vm.state.test {
            assertEquals(FeedUiState.Loading, awaitItem())
            val ready = awaitItem() as FeedUiState.Ready
            assertEquals(listOf("m2", "m1"), ready.moments.map { it.id })
            assertEquals("c1", ready.nextCursor)
        }
    }

    @Test fun noFamilyIsItsOwnState() = runTest(dispatcher) {
        repository.context = ApiResult.Success(null)
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        assertEquals(FeedUiState.NoFamily, vm.state.value)
    }

    @Test fun failureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        repository.feedPages[null] = OFFLINE
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        assertEquals(FeedUiState.Failed(ApiError.Network), vm.state.value)
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(emptyList(), null))
        vm.load()
        advanceUntilIdle()
        assertTrue("empty feed is Ready with no moments", ready(vm).moments.isEmpty())
    }

    @Test fun loadMoreAppendsOlderPageSkipsDuplicatesAndStopsAtTheEnd() = runTest(dispatcher) {
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m3"), moment("m2")), "c1"))
        repository.feedPages["c1"] = ApiResult.Success(MomentFeedPage(listOf(moment("m2"), moment("m1")), null))
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        vm.loadMore()
        assertTrue(ready(vm).loadingMore)
        advanceUntilIdle()
        assertEquals(listOf("m3", "m2", "m1"), ready(vm).moments.map { it.id })
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(null, "c1"), repository.feedCursors)
    }

    @Test fun failedLoadMoreKeepsMomentsAndCanBeRetried() = runTest(dispatcher) {
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m2")), "c1"))
        repository.feedPages["c1"] = OFFLINE
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertTrue(ready(vm).moreFailed)
        repository.feedPages["c1"] = ApiResult.Success(MomentFeedPage(listOf(moment("m1")), null))
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("m2", "m1"), ready(vm).moments.map { it.id })
    }

    @Test fun refreshReplacesWithNewestPageAndKeepsListWhenItFails() = runTest(dispatcher) {
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m1")), null))
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m2"), moment("m1")), null))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf("m2", "m1"), ready(vm).moments.map { it.id })

        repository.feedPages[null] = OFFLINE
        vm.notices.test {
            vm.refresh()
            assertEquals("Could not refresh the feed.", awaitItem())
        }
        assertEquals(listOf("m2", "m1"), ready(vm).moments.map { it.id })
        assertEquals(false, ready(vm).refreshing)
    }

    @Test fun photoIsFetchedOnceAndAFailedOneCanBeRetried() = runTest(dispatcher) {
        val vm = FeedViewModel(repository)
        repository.photoResult = OFFLINE
        vm.loadPhoto("p1")
        advanceUntilIdle()
        assertEquals(PhotoLoad.Failed, vm.photos.value["p1"])
        repository.photoResult = ApiResult.Success(byteArrayOf(7))
        vm.loadPhoto("p1")
        advanceUntilIdle()
        vm.loadPhoto("p1")
        advanceUntilIdle()
        assertTrue(vm.photos.value["p1"] is PhotoLoad.Loaded)
        assertEquals(listOf("p1", "p1"), repository.photoRequests)
    }

    @Test fun reactingUpdatesOnlyThatMomentAndRollsBackOnFailure() = runTest(dispatcher) {
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m2"), moment("m1")), null))
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        vm.react("m1", ReactionType.LIKE)
        advanceUntilIdle()
        val liked = ReactionSummary(ReactionCounts(1, 0, 0, 0, 0), ReactionType.LIKE)
        assertEquals(listOf(ReactionSummary.NONE, liked), ready(vm).moments.map { it.reactions })

        repository.reactionResult = { _, _ -> OFFLINE }
        vm.notices.test {
            vm.react("m1", ReactionType.SAD)
            assertEquals(ReactionType.SAD, ready(vm).moments[1].reactions.myReaction)
            assertEquals("Could not save your reaction.", awaitItem())
        }
        assertEquals(liked, ready(vm).moments[1].reactions)
        assertEquals(listOf("m1" to ReactionType.LIKE, "m1" to ReactionType.SAD), repository.reactionCalls)
    }

    // Offline cache (#38)

    private val savedAt = Instant.parse("2020-01-01T08:00:00Z")
    private fun cache(vararg ids: String) {
        repository.savedFeed = SavedFeed(MomentFeedPage(ids.map { moment(it) }, "c-cached"), savedAt)
    }

    @Test fun offlineKeepsTheCachedPagesWithTheirCursorAndAge() = runTest(dispatcher) {
        cache("m2", "m1")
        repository.feedPages[null] = OFFLINE
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        val ready = ready(vm)
        assertEquals(listOf("m2", "m1"), ready.moments.map { it.id })
        assertEquals("c-cached", ready.nextCursor)
        assertEquals(savedAt, ready.savedAt)
        assertEquals(false, ready.refreshing)
    }

    @Test fun cachedPagesShowFirstThenTheNewestPageReplacesThem() = runTest(dispatcher) {
        cache("m1")
        repository.feedPages[null] = ApiResult.Success(MomentFeedPage(listOf(moment("m2"), moment("m1")), null))
        val vm = FeedViewModel(repository)
        vm.state.test {
            assertEquals(FeedUiState.Loading, awaitItem())
            val cached = awaitItem() as FeedUiState.Ready
            assertEquals(listOf("m1"), cached.moments.map { it.id })
            assertTrue(cached.refreshing)
            val fresh = awaitItem() as FeedUiState.Ready
            assertEquals(listOf("m2", "m1"), fresh.moments.map { it.id })
            assertTrue(fresh.savedAt!! > savedAt)
        }
    }

    @Test fun aFamilyTheCallerLostShowsNoCachedMoments() = runTest(dispatcher) {
        cache("m1")
        repository.feedPages[null] = NOT_FOUND
        val vm = FeedViewModel(repository)
        advanceUntilIdle()
        assertEquals(FeedUiState.Failed(NOT_FOUND.error), vm.state.value)
    }
}
