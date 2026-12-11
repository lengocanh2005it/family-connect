package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxBadgeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = FakeNotificationsRepository()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsTheUnreadCountAndPollsWhileVisible() = runTest(dispatcher) {
        repo.unread = ApiResult.Success(3)
        val vm = InboxBadgeViewModel(repo)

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
        val vm = InboxBadgeViewModel(repo)
        val visible = backgroundScope.launch { vm.refreshWhileVisible() }
        runCurrent()

        repo.unread = ApiResult.Failure(ApiError.Network)
        advanceTimeBy(InboxBadgeViewModel.REFRESH_INTERVAL_MS + 1)

        assertEquals(2, vm.count.value)
        visible.cancel()
    }
}
