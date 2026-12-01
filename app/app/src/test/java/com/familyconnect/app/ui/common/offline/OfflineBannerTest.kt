package com.familyconnect.app.ui.common.offline

import app.cash.turbine.test
import com.familyconnect.app.core.network.ConnectivityObserver
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineBannerTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-01T10:00:00Z")

    @Before fun setMain() = Dispatchers.setMain(dispatcher)

    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun followsTheNetworkAndStartsOnline() = runTest(dispatcher) {
        val online = MutableStateFlow(true)
        val vm = ConnectivityViewModel(object : ConnectivityObserver {
            override val online = online
        })
        vm.offline.test {
            assertFalse(awaitItem())
            online.value = false
            assertTrue(awaitItem())
            online.value = true
            assertFalse(awaitItem())
        }
    }

    @Test fun noBannerWhileOnlineEvenWithOldData() {
        assertNull(OfflineText.banner(false, now.minus(Duration.ofDays(2)), now))
    }

    @Test fun offlineSaysItShowsSavedData() {
        assertEquals(OfflineText.OFFLINE, OfflineText.banner(true, null, now))
        assertEquals(OfflineText.OFFLINE, OfflineText.banner(true, now.minus(Duration.ofMinutes(2)), now))
    }

    @Test fun staleSavedDataSaysHowOldItIs() {
        assertEquals("${OfflineText.OFFLINE} · updated 5 min ago", OfflineText.banner(true, now.minus(Duration.ofMinutes(5)), now))
        assertEquals("${OfflineText.OFFLINE} · updated 3 h ago", OfflineText.banner(true, now.minus(Duration.ofMinutes(200)), now))
        assertEquals("${OfflineText.OFFLINE} · updated 2 d ago", OfflineText.banner(true, now.minus(Duration.ofHours(50)), now))
    }
}
