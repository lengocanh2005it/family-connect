package com.familyconnect.app.ui.home.share

import app.cash.turbine.test
import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.api.location.OwnShareStatus
import com.familyconnect.app.core.location.ENDED_ELSEWHERE_MESSAGE
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.PERMISSION_LOST_MESSAGE
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.StartShareResult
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private suspend fun LocationSharingController.start() =
        startSharing(request, "cmd-1", hasPermission = true, precise = true)

    @Test fun liveShareIdFollowsTheShareFromStartToStop() = runTest(dispatcher) {
        val sharing = controller()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        vm.liveShareId.test {
            assertNull(awaitItem())
            sharing.start()
            assertEquals("share-1", awaitItem())
            sharing.stopSharing()
            assertNull(awaitItem())
        }
    }

    @Test fun dueUpdatePublishesAndAnEndedShareRaisesAMessage() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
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

    @Test fun revokedPermissionStopsTheShareAndSaysWhy() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        vm.message.test {
            assertNull(awaitItem())
            vm.publishIfDue(hasPermission = false, precise = false)
            assertEquals(PERMISSION_LOST_MESSAGE, awaitItem())
        }
        assertEquals(listOf("share-1"), shares.stops)
        assertNull(vm.liveShareId.value)
    }

    @Test fun aRestoredShareTheServerAlreadyStoppedRaisesTheNoticeOnce() = runTest(dispatcher) {
        val store = FakeActiveShareStore()
        fun TestScope.controllerOn(store: FakeActiveShareStore) = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn),
            CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)), store, { "me" },
        )
        controllerOn(store).start()
        shares.ownShareResult = { _, _, _ -> ApiResult.Success(OwnShareStatus("share-1", "STOPPED", FAKE_SHARE_EXPIRES, now)) }

        val restarted = controllerOn(store)
        val vm = ForegroundShareUpdatesViewModel(restarted, clock)
        vm.message.test {
            assertNull(awaitItem())
            restarted.restoredState()
            assertEquals(ENDED_ELSEWHERE_MESSAGE, awaitItem())
        }
        runCurrent()
        assertNull(restarted.restoreNotice.value)
    }

    @Test fun returningAfterMissingAnUpdateShowsTheBackgroundNoticeUntilDismissed() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        runCurrent()

        vm.onBackgrounded()
        now = now.plusSeconds(30)
        vm.onForegrounded()
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)

        vm.dismissBackgroundGapNotice()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun aShortTripToTheBackgroundShowsNoNotice() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)

        vm.onBackgrounded()
        now = now.plusSeconds(29)
        vm.onForegrounded()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun noNoticeWithoutALiveShare() = runTest(dispatcher) {
        val vm = ForegroundShareUpdatesViewModel(controller(), clock)

        vm.onBackgrounded()
        now = now.plusSeconds(600)
        vm.onForegrounded()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun aShareRestoredAfterTheAppWasKilledShowsTheNoticeWhenUpdatesWereMissed() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        now = now.plusSeconds(120)

        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)
    }

    @Test fun aShareStartedWhileTheAppIsOpenShowsNoNotice() = runTest(dispatcher) {
        val sharing = controller()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        runCurrent()

        sharing.start()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun theNoticeDisappearsWhenTheShareEnds() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        vm.onBackgrounded()
        now = now.plusSeconds(60)
        vm.onForegrounded()
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)

        sharing.stopSharing()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun aNewShareAfterAnEndedOneDoesNotInheritItsNotice() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = ForegroundShareUpdatesViewModel(sharing, clock)
        vm.onBackgrounded()
        now = now.plusSeconds(60)
        vm.onForegrounded()
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)

        sharing.stopSharing()
        runCurrent()
        shares.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", now, FAKE_SHARE_EXPIRES))
        }
        assertEquals(StartShareResult.Started, sharing.startSharing(request, "cmd-2", hasPermission = true, precise = true))
        runCurrent()
        assertEquals("share-2", vm.liveShareId.value)
        assertFalse(vm.backgroundGapNotice.value)
    }
}
