package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import com.familyconnect.app.core.realtime.HINT_DEBOUNCE_MS
import com.familyconnect.app.core.realtime.RealtimeEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxBadgeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = FakeNotificationsRepository()
    private val hints = FakeRealtimeHints()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsTheUnreadCountAndPollsWhileVisible() = runTest(dispatcher) {
        repo.unread = ApiResult.Success(3)
        val vm = InboxBadgeViewModel(repo, hints)

        vm.count.test {
            assertEquals(0, awaitItem())
            val visible = backgroundScope.launch { vm.refreshWhileVisible() }
            runCurrent()
            assertEquals(3, awaitItem())

            repo.unread = ApiResult.Success(4)
            advanceTimeBy(InboxBadgeViewModel.REFRESH_INTERVAL_MS + 1)
            assertEquals(4, awaitItem())

            visible.cancel()
            repo.unread = ApiResult.Success(9)
            advanceTimeBy(InboxBadgeViewModel.REFRESH_INTERVAL_MS * 3)
            expectNoEvents()
        }
    }

    @Test
    fun aFailedRefreshKeepsTheLastCount() = runTest(dispatcher) {
        repo.unread = ApiResult.Success(2)
        val vm = InboxBadgeViewModel(repo, hints)
        val visible = backgroundScope.launch { vm.refreshWhileVisible() }
        runCurrent()

        repo.unread = ApiResult.Failure(ApiError.Network)
        advanceTimeBy(InboxBadgeViewModel.REFRESH_INTERVAL_MS + 1)

        assertEquals(2, vm.count.value)
        visible.cancel()
    }

    @Test
    fun aNotificationOrChatHintRefetchesTheCountWithoutWaitingForThePoll() = runTest(dispatcher) {
        val vm = InboxBadgeViewModel(repo, hints)
        runCurrent()

        repo.unread = ApiResult.Success(1)
        hints.events.emit(RealtimeEvent.NotificationCreated("n-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        assertEquals(1, vm.count.value)

        repo.unread = ApiResult.Success(2)
        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        assertEquals(2, vm.count.value)

        repo.unread = ApiResult.Success(5)
        hints.events.emit(RealtimeEvent.Resync)
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        assertEquals(5, vm.count.value)
    }

    @Test
    fun aBurstOfHintsIsOneRequestAndOtherHintsAreNone() = runTest(dispatcher) {
        val vm = InboxBadgeViewModel(repo, hints)
        runCurrent()

        hints.events.emit(RealtimeEvent.MomentCreated("family-1", "moment-1"))
        hints.events.emit(RealtimeEvent.LocationUpdated("family-1", "profile-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS * 3)
        assertEquals(0, repo.unreadCalls)

        repo.unread = ApiResult.Success(5)
        repeat(5) {
            hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-$it"))
            hints.events.emit(RealtimeEvent.NotificationCreated("n-1"))
            advanceTimeBy(HINT_DEBOUNCE_MS / 10)
        }
        assertEquals(0, repo.unreadCalls)
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)

        assertEquals(1, repo.unreadCalls)
        assertEquals(5, vm.count.value)
    }

    @Test
    fun steadyHintsDoNotPostponeTheRefetch() = runTest(dispatcher) {
        InboxBadgeViewModel(repo, hints)
        runCurrent()

        repeat(10) {
            hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-$it"))
            advanceTimeBy(HINT_DEBOUNCE_MS / 2)
        }

        assertTrue("refetched ${repo.unreadCalls} times", repo.unreadCalls >= 3)
    }
}
