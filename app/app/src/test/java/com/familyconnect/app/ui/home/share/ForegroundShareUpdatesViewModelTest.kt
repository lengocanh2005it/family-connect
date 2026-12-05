package com.familyconnect.app.ui.home.share

import app.cash.turbine.test
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundShareUpdatesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private var now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }
    private val shares = FakeLocationShareRepository()
    private val request = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)

    private fun TestScope.controller() = LocationSharingController(
        shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn),
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)), FakeActiveShareStore(), { "me" },
    )

    @Test fun liveShareIdFollowsTheShareFromStartToStop() = runTest(dispatcher) {
        val sharing = controller()
        val vm = ForegroundShareUpdatesViewModel(sharing)
        vm.liveShareId.test {
            assertNull(awaitItem())
            sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
            assertEquals("share-1", awaitItem())
            sharing.stopSharing()
            assertNull(awaitItem())
        }
    }

    @Test fun dueUpdatePublishesAndAnEndedShareRaisesAMessage() = runTest(dispatcher) {
        val sharing = controller()
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        val vm = ForegroundShareUpdatesViewModel(sharing)
        vm.message.test {
            assertNull(awaitItem())

            now = now.plusSeconds(30)
            vm.publishIfDue(hasPermission = true, precise = true)
            runCurrent()
            assertEquals(2, shares.publishes.size)
            expectNoEvents()

            now = now.plusSeconds(30)
            shares.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, null)) }
            vm.publishIfDue(hasPermission = true, precise = true)
            assertEquals("Location sharing has ended.", awaitItem())

            vm.clearMessage()
            assertNull(awaitItem())
        }
    }
}
