package com.familyconnect.app.ui.common.components

import app.cash.turbine.test
import com.familyconnect.app.core.network.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
class OfflineBannerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private class FakeConnectivityMonitor(online: Boolean) : ConnectivityMonitor {
        override val isOnline = MutableStateFlow(online)
    }

    @Test fun bannerFollowsTheConnection() = runTest(dispatcher) {
        val monitor = FakeConnectivityMonitor(online = true)
        val vm = OfflineBannerViewModel(monitor)
        vm.isOffline.test {
            assertFalse(awaitItem())
            monitor.isOnline.value = false
            assertEquals(true, awaitItem())
            monitor.isOnline.value = true
            assertEquals(false, awaitItem())
        }
    }

    @Test fun startingOfflineShowsTheBanner() = runTest(dispatcher) {
        val vm = OfflineBannerViewModel(FakeConnectivityMonitor(online = false))
        vm.isOffline.test {
            assertFalse("never flashes before the first reading", awaitItem())
            assertEquals(true, awaitItem())
        }
    }

    @Test fun beforeAnyReadingTheBannerIsHidden() {
        val vm = OfflineBannerViewModel(FakeConnectivityMonitor(online = false))
        assertFalse(vm.isOffline.value)
    }
}
