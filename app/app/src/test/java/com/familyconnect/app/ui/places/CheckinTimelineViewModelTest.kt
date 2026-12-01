package com.familyconnect.app.ui.places

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinPage
import com.familyconnect.app.testing.FakePlacesRepository
import com.familyconnect.app.testing.OFFLINE
import com.familyconnect.app.testing.checkin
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
class CheckinTimelineViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakePlacesRepository()
    private fun ready(vm: CheckinTimelineViewModel) = vm.state.value as TimelineUiState.Ready

    @Test fun firstLoadEmitsLoadingThenNewestPage() = runTest(dispatcher) {
        repository.timelinePages[null] = ApiResult.Success(CheckinPage(listOf(checkin("c2"), checkin("c1")), "k1"))
        val vm = CheckinTimelineViewModel(repository)
        vm.state.test {
            assertEquals(TimelineUiState.Loading, awaitItem())
            val ready = awaitItem() as TimelineUiState.Ready
            assertEquals(listOf("c2", "c1"), ready.items.map { it.id })
            assertEquals("k1", ready.nextCursor)
        }
    }

    @Test fun failureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        repository.timelinePages[null] = OFFLINE
        val vm = CheckinTimelineViewModel(repository)
        advanceUntilIdle()
        assertEquals(TimelineUiState.Failed(ApiError.Network), vm.state.value)
        repository.timelinePages[null] = ApiResult.Success(CheckinPage(emptyList(), null))
        vm.load()
        advanceUntilIdle()
        assertTrue(ready(vm).items.isEmpty())
    }

    @Test fun loadMoreAppendsOlderEntriesSkipsDuplicatesAndRetriesAfterFailure() = runTest(dispatcher) {
        repository.timelinePages[null] = ApiResult.Success(CheckinPage(listOf(checkin("c3"), checkin("c2")), "k1"))
        repository.timelinePages["k1"] = OFFLINE
        val vm = CheckinTimelineViewModel(repository)
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertTrue(ready(vm).moreFailed)
        repository.timelinePages["k1"] = ApiResult.Success(CheckinPage(listOf(checkin("c2"), checkin("c1")), null))
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("c3", "c2", "c1"), ready(vm).items.map { it.id })
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(null, "k1", "k1"), repository.timelineCursors)
    }
}
