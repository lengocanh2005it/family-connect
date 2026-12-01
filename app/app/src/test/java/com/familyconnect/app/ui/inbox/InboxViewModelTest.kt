package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.InboxTarget
import com.familyconnect.app.testing.FakeRealtimeEvents
import com.familyconnect.app.testing.messageHint
import com.familyconnect.app.testing.notificationHint
import com.familyconnect.app.repository.notificationrepository.NotificationRepository.Page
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
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class InboxViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeNotificationRepository()
    private val realtime = FakeRealtimeEvents()
    private val group = inboxItem("n1", count = 5)
    private val dm = inboxItem("n2", target = InboxTarget.Conversation("dm-1"))

    private fun content(vm: InboxViewModel) = vm.state.value as InboxUiState.Content

    @Test fun firstLoadEmitsLoadingThenRows() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group, dm), "c1")
        val vm = InboxViewModel(repository, realtime.dispatcher)
        vm.state.test {
            assertEquals(InboxUiState.Loading, awaitItem())
            assertEquals(InboxUiState.Content(listOf(group, dm), "c1"), awaitItem())
        }
    }

    @Test fun noRowsIsEmptyNotError() = runTest(dispatcher) {
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        assertEquals(InboxUiState.Empty(), vm.state.value)
    }

    @Test fun firstLoadFailureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        repository.pageFailures += ApiError.Network
        repository.pages[null] = Page(listOf(group), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        assertTrue(vm.state.value is InboxUiState.Error)
        vm.load()
        advanceUntilIdle()
        assertEquals(listOf(group), content(vm).items)
    }

    @Test fun loadMoreAppendsNextPageAndSkipsRowsAlreadyShown() = runTest(dispatcher) {
        val moved = inboxItem("n1", count = 6)
        val older = inboxItem("n3")
        repository.pages[null] = Page(listOf(group, dm), "c1")
        repository.pages["c1"] = Page(listOf(moved, older), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.loadMore()
        assertTrue(content(vm).isLoadingMore)
        advanceUntilIdle()
        assertEquals(InboxUiState.Content(listOf(group, dm, older), null), vm.state.value)
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(null, "c1"), repository.requestedCursors)
    }

    @Test fun loadMoreFailureKeepsRowsAndFlagsRetry() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), "c1")
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        repository.pageFailures += ApiError.Network
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(InboxUiState.Content(listOf(group), "c1", loadMoreFailed = true), vm.state.value)
    }

    @Test fun refreshReplacesRowsAndFailureKeepsThemWithMessage() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.events.test {
            repository.pageFailures += ApiError.Network
            vm.refresh()
            assertTrue(content(vm).isRefreshing)
            advanceUntilIdle()
            assertEquals(InboxUiState.Content(listOf(group), null), vm.state.value)
            assertTrue(awaitItem() is InboxEvent.Message)

            repository.pages[null] = Page(listOf(dm, group), null)
            vm.refresh()
            advanceUntilIdle()
            assertEquals(listOf(dm, group), content(vm).items)
            expectNoEvents()
        }
    }

    @Test fun openingUnreadRowMarksItReadThenOpensTarget() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.events.test {
            vm.open(group)
            advanceUntilIdle()
            assertEquals(InboxEvent.Open(InboxTarget.Conversation("conv-1")), awaitItem())
        }
        assertEquals(listOf("n1"), repository.markedRead)
        assertTrue(content(vm).items.single().isRead)
    }

    @Test fun openingReadRowDoesNotCallMarkRead() = runTest(dispatcher) {
        val read = inboxItem("n1", isRead = true)
        repository.pages[null] = Page(listOf(read), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.events.test {
            vm.open(read)
            advanceUntilIdle()
            assertTrue(awaitItem() is InboxEvent.Open)
        }
        assertTrue(repository.markedRead.isEmpty())
    }

    @Test fun deletedTargetRemovesRowAndDoesNotNavigate() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group, dm), null)
        repository.markReadResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.events.test {
            vm.open(group)
            advanceUntilIdle()
            assertEquals(InboxEvent.Message(InboxViewModel.GONE_MESSAGE), awaitItem())
            expectNoEvents()
        }
        assertEquals(listOf(dm), content(vm).items)
    }

    @Test fun deletingLastRowLeavesEmptyState() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        repository.markReadResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.open(group)
        advanceUntilIdle()
        assertEquals(InboxUiState.Empty(), vm.state.value)
    }

    @Test fun markReadNetworkFailureStillOpensAndKeepsRowUnread() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        repository.markReadResult = ApiResult.Failure(ApiError.Network)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.events.test {
            vm.open(group)
            advanceUntilIdle()
            assertTrue(awaitItem() is InboxEvent.Open)
        }
        assertFalse(content(vm).items.single().isRead)
    }

    @Test fun markAllReadIsOptimisticAndRevertsOnFailure() = runTest(dispatcher) {
        val read = inboxItem("n3", isRead = true)
        repository.pages[null] = Page(listOf(group, dm, read), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.markAllRead()
        assertFalse(content(vm).hasUnread)
        advanceUntilIdle()
        assertEquals(1, repository.markAllReadCalls)

        vm.refresh()
        advanceUntilIdle()
        repository.markAllReadResult = ApiResult.Failure(ApiError.Network)
        vm.events.test {
            vm.markAllRead()
            advanceUntilIdle()
            assertTrue(awaitItem() is InboxEvent.Message)
        }
        assertEquals(listOf(group, dm, read), content(vm).items)
    }

    @Test fun markAllReadWithNothingUnreadDoesNotCallApi() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(inboxItem("n1", isRead = true)), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        advanceUntilIdle()
        vm.markAllRead()
        advanceUntilIdle()
        assertEquals(0, repository.markAllReadCalls)
    }

    @Test fun groupRowTitleShowsCount() {
        assertEquals("5 new messages in the family chat", inboxTitle(group))
        assertEquals("1 new message in the family chat", inboxTitle(inboxItem("x")))
    }

    @Test fun notificationHintPutsNewRowsOnTopWithoutASpinnerAndKeepsOlderPages() = runTest(dispatcher) {
        val older = inboxItem("n3")
        repository.pages[null] = Page(listOf(group), "c1")
        repository.pages["c1"] = Page(listOf(older), "c2")
        val vm = InboxViewModel(repository, realtime.dispatcher)
        settle()
        vm.loadMore()
        settle()
        backgroundScope.launch { vm.followRealtime() }
        settle()
        val fresh = inboxItem("n9")
        val groupUpdated = group.copy(count = 6)
        repository.pages[null] = Page(listOf(fresh, groupUpdated), "c1")
        vm.state.test {
            assertEquals(listOf(group, older), (awaitItem() as InboxUiState.Content).items)
            realtime.hint(notificationHint())
            val content = awaitItem() as InboxUiState.Content
            assertEquals(listOf(fresh, groupUpdated, older), content.items)
            assertEquals("c2", content.nextCursor)
            assertFalse(content.isRefreshing)
        }
    }

    @Test fun notificationHintTurnsEmptyIntoRowsAndRetriesAnError() = runTest(dispatcher) {
        repository.pageFailures += ApiError.Network
        val vm = InboxViewModel(repository, realtime.dispatcher)
        backgroundScope.launch { vm.followRealtime() }
        settle()
        assertTrue(vm.state.value is InboxUiState.Error)
        realtime.hint(notificationHint())
        settle()
        assertEquals(InboxUiState.Empty(), vm.state.value)
        repository.pages[null] = Page(listOf(dm), null)
        realtime.ready()
        settle()
        assertEquals(listOf(dm), content(vm).items)
    }

    @Test fun aFailedHintRefreshKeepsRowsQuietly() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        backgroundScope.launch { vm.followRealtime() }
        settle()
        vm.events.test {
            repository.pageFailures += ApiError.Network
            realtime.hint(notificationHint())
            settle()
            expectNoEvents()
        }
        assertEquals(listOf(group), content(vm).items)
    }

    @Test fun messageHintsDoNotRefreshTheInboxAndCollectionStops() = runTest(dispatcher) {
        val vm = InboxViewModel(repository, realtime.dispatcher)
        val following = backgroundScope.launch { vm.followRealtime() }
        settle()
        realtime.hint(messageHint("conv-1", "m1"))
        settle()
        assertEquals(listOf<String?>(null), repository.requestedCursors)
        following.cancel()
        settle()
        assertFalse(realtime.hasSubscribers)
    }

    @Test fun followingAgainCatchesUpOnNotificationsMissedWhileStopped() = runTest(dispatcher) {
        repository.pages[null] = Page(listOf(group), null)
        val vm = InboxViewModel(repository, realtime.dispatcher)
        val first = backgroundScope.launch { vm.followRealtime() }
        settle()
        // The first follow only listens: the initial load already has the rows.
        assertEquals(listOf<String?>(null), repository.requestedCursors)
        // A chat opened from the Inbox is on top: the hint reaches no one.
        first.cancel()
        settle()
        repository.pages[null] = Page(listOf(dm, group), null)
        realtime.hint(notificationHint())
        settle()

        backgroundScope.launch { vm.followRealtime() }
        settle()
        assertEquals(listOf(dm, group), content(vm).items)
    }

    /** Runs the followers too: advanceUntilIdle stops once only backgroundScope work is left. */
    private fun TestScope.settle() {
        advanceTimeBy(1_000)
        runCurrent()
    }
}
