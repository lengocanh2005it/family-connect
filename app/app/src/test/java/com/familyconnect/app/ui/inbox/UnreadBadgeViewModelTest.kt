package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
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

    @Test fun refreshShowsCountAndKeepsLastCountOnFailure() = runTest(dispatcher) {
        val vm = UnreadBadgeViewModel(repository)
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
}
