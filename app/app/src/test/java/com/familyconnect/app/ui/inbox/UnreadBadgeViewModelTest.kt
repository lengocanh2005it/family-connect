package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.testing.FakeRealtimeEvents
import com.familyconnect.app.testing.messageHint
import com.familyconnect.app.testing.notificationHint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class UnreadBadgeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeNotificationRepository()
    private val realtime = FakeRealtimeEvents()

    @Test fun refreshShowsCountAndKeepsLastCountOnFailure() = runTest(dispatcher) {
        val vm = UnreadBadgeViewModel(repository, realtime.dispatcher)
        vm.count.test {
            assertEquals(0, awaitItem())
            repository.unread = ApiResult.Success(3)
            vm.refresh()
            assertEquals(3, awaitItem())
            repository.unread = ApiResult.Failure(ApiError.Network)
            vm.refresh()
            advanceUntilIdle()
            expectNoEvents()
        }
        assertEquals(3, vm.count.value)
    }

    @Test fun notificationHintsAndRefetchEverythingRefreshTheBadge() = runTest(dispatcher) {
        val vm = UnreadBadgeViewModel(repository, realtime.dispatcher)
        val following = backgroundScope.launch { vm.followRealtime() }
        settle()
        vm.count.test {
            assertEquals(0, awaitItem())
            repository.unread = ApiResult.Success(1)
            realtime.hint(notificationHint())
            assertEquals(1, awaitItem())
            repository.unread = ApiResult.Success(2)
            realtime.hint(messageHint("conv-1", "m1"))
            settle()
            expectNoEvents()
            realtime.ready()
            assertEquals(2, awaitItem())
        }
        following.cancel()
        settle()
        assertFalse(realtime.hasSubscribers)
    }

    @Test fun onlyTheNewestReloadSetsTheCount() = runTest(dispatcher) {
        val vm = UnreadBadgeViewModel(repository, realtime.dispatcher)
        backgroundScope.launch { vm.followRealtime() }
        settle()
        val slow = kotlinx.coroutines.CompletableDeferred<ApiResult<Int>>()
        repository.unreadAnswer = { slow.await() }
        vm.refresh() // the map resumes: this call hangs
        settle()
        repository.unreadAnswer = { ApiResult.Success(3) }
        realtime.hint(notificationHint()) // a newer reload answers first
        settle()
        assertEquals(3, vm.count.value)

        slow.complete(ApiResult.Success(5)) // the older answer arrives last
        settle()
        assertEquals(3, vm.count.value)
    }

    /** Runs the followers too: advanceUntilIdle stops once only backgroundScope work is left. */
    private fun TestScope.settle() {
        advanceTimeBy(1_000)
        runCurrent()
    }
}
