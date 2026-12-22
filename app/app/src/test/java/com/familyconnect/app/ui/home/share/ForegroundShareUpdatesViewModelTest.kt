package com.familyconnect.app.ui.home.share

import app.cash.turbine.test
import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.api.location.OwnShareStatus
import com.familyconnect.app.core.location.BackgroundAccess
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.ENDED_ELSEWHERE_MESSAGE
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.PERMISSION_LOST_MESSAGE
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.MovementObservation
import com.familyconnect.app.core.location.MovementObservationSource
import com.familyconnect.app.core.location.MovementTracker
import com.familyconnect.app.core.location.SHARE_ENDED_MESSAGE
import com.familyconnect.app.core.location.START_FAILED_MESSAGE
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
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

    private fun viewModel(
        sharing: LocationSharingController,
        background: BackgroundSharing = BackgroundSharing(sharing),
        observations: MovementObservationSource = MovementObservationSource { emptyFlow() },
    ) =
        ForegroundShareUpdatesViewModel(
            sharing, clock, background,
            MovementTracker(
                observations, sharing, MutableStateFlow(SessionState.SignedIn),
                CoroutineScope(SupervisorJob() + dispatcher), nowMs = { 0L },
            ),
        )

    private val allowed = BackgroundAccess(hasLocation = true, precise = true, notificationsVisible = true)

    private suspend fun LocationSharingController.start() =
        startSharing(request, "cmd-1", hasPermission = true, precise = true)

    @Test fun liveShareIdFollowsTheShareFromStartToStop() = runTest(dispatcher) {
        val sharing = controller()
        val vm = viewModel(sharing)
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
        val vm = viewModel(sharing)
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
        val vm = viewModel(sharing)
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
        val vm = viewModel(restarted)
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
        val vm = viewModel(sharing)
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
        val vm = viewModel(sharing)

        vm.onBackgrounded()
        now = now.plusSeconds(29)
        vm.onForegrounded()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun noNoticeWithoutALiveShare() = runTest(dispatcher) {
        val vm = viewModel(controller())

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

        val vm = viewModel(sharing)
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)
    }

    @Test fun aShareStartedWhileTheAppIsOpenShowsNoNotice() = runTest(dispatcher) {
        val sharing = controller()
        val vm = viewModel(sharing)
        runCurrent()

        sharing.start()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
    }

    @Test fun theNoticeDisappearsWhenTheShareEnds() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = viewModel(sharing)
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
        val vm = viewModel(sharing)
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

    @Test fun theForegroundLoopYieldsWhileTheServiceRuns() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val background = BackgroundSharing(sharing)
        val vm = viewModel(sharing, background)
        val service = launch { background.run("share-1") { allowed } }
        runCurrent()

        now = now.plusSeconds(30)
        vm.publishIfDue(hasPermission = true, precise = true)
        runCurrent()
        assertEquals(1, shares.publishes.size)

        service.cancel()
        runCurrent()
        vm.publishIfDue(hasPermission = true, precise = true)
        runCurrent()
        assertEquals(2, shares.publishes.size)
    }

    @Test fun updatesSentByTheServiceShowNoGapNotice() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val background = BackgroundSharing(sharing)
        val vm = viewModel(sharing, background)
        val service = launch { background.run("share-1") { allowed } }
        runCurrent()
        vm.onBackgrounded()
        now = now.plusSeconds(600)
        assertEquals(StartShareResult.AlreadyInProgress, sharing.start())
        sharing.publishUpdate(hasPermission = true, precise = true)
        now = now.plusSeconds(40)

        vm.onForegrounded()
        runCurrent()
        assertFalse(vm.backgroundGapNotice.value)
        service.cancel()
    }

    @Test fun aServiceThatDiedInTheBackgroundStillLeavesTheGapNotice() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = viewModel(sharing)
        runCurrent()
        vm.onBackgrounded()
        now = now.plusSeconds(60)
        sharing.publishUpdate(hasPermission = true, precise = true)
        now = now.plusSeconds(600)

        vm.onForegrounded()
        runCurrent()
        assertTrue(vm.backgroundGapNotice.value)
    }

    @Test fun theServiceIsStartedOnlyForTheRequestedLiveShareAndOnlyOnce() = runTest(dispatcher) {
        val sharing = controller()
        val background = BackgroundSharing(sharing)
        val vm = viewModel(sharing, background)
        sharing.start()
        runCurrent()
        assertNull(vm.backgroundStart.value)

        background.requestForActiveShare()
        runCurrent()
        assertEquals("share-1", vm.backgroundStart.value)

        val service = launch { background.run("share-1") { allowed } }
        runCurrent()
        assertNull(vm.backgroundStart.value)

        service.cancel()
        runCurrent()
        assertNull(vm.backgroundStart.value)
    }

    @Test fun aRefusedServiceStartIsExplainedOnce() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val background = BackgroundSharing(sharing)
        background.requestForActiveShare()
        val vm = viewModel(sharing, background)
        runCurrent()

        vm.backgroundStartFailed()
        runCurrent()

        assertEquals(START_FAILED_MESSAGE, vm.message.value)
        assertNull(vm.backgroundStart.value)
        assertNull(background.notice.value)
        assertEquals("share-1", vm.liveShareId.value)
    }

    @Test fun anObservationIsPublishedThroughTheEventPolicy() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val observations = TestMovementSource()
        val vm = viewModel(sharing, observations = observations)
        backgroundScope.launch { vm.trackMovement { true } }
        runCurrent()

        now = now.plusSeconds(15)
        observations.emit(MovementObservation(0L, 10.001, 106.0, 8f, 3f))
        runCurrent()
        assertEquals(2, shares.publishes.size)
        assertEquals(10.001, shares.publishes.last().second.lat, 0.0)
        assertNull(vm.message.value)
    }

    @Test fun anObservationThatFindsTheShareEndedRaisesTheMessage() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val observations = TestMovementSource()
        val vm = viewModel(sharing, observations = observations)
        backgroundScope.launch { vm.trackMovement { true } }
        runCurrent()

        shares.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, null)) }
        now = now.plusSeconds(15)
        observations.emit(MovementObservation(0L, 10.001, 106.0, 8f, 3f))
        runCurrent()
        assertEquals(SHARE_ENDED_MESSAGE, vm.message.value)
        assertNull(vm.liveShareId.value)
    }

    @Test fun anUnconfirmedStopIsReportedUntilTheServerAnswers() = runTest(dispatcher) {
        val sharing = controller()
        sharing.start()
        val vm = viewModel(sharing)
        shares.stopResult = { ApiResult.Failure(ApiError.Network) }
        sharing.stopSharing()
        runCurrent()
        assertTrue(vm.stopUnconfirmed.value)

        shares.stopResult = { ApiResult.Success(Unit) }
        sharing.stopSharing()
        runCurrent()
        assertFalse(vm.stopUnconfirmed.value)
    }

    private class TestMovementSource : MovementObservationSource {
        private val observations = MutableSharedFlow<MovementObservation>(extraBufferCapacity = 16)
        override fun observations(intervalMs: Long): Flow<MovementObservation> = observations
        suspend fun emit(observation: MovementObservation) { observations.emit(observation) }
    }
}
