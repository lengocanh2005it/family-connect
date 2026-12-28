package com.familyconnect.app.ui.home

import com.familyconnect.app.R
import app.cash.turbine.test
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.StartShareResult
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.ui.home.share.ShareRequest
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.location.FAKE_SHARE_STARTED
import com.familyconnect.app.ui.home.places.FakePlacesRepository
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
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
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val clock = MutableTestClock(Instant.parse("2026-11-28T10:00:00Z"))
    private val shares = FakeLocationShareRepository()
    private val fixes = FakeLocationFixSource()
    private val request = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)

    private fun TestScope.controller() = LocationSharingController(
        shares, fixes, clock, MutableStateFlow(SessionState.SignedIn),
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)), FakeActiveShareStore(), { "me" },
    )

    private class Families(val repository: FamilyRepository = mockk()) : FamilyRepository by repository {
        var id = "family"
        var pending: CompletableDeferred<Unit>? = null

        override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> {
            check(!networkOnly)
            pending?.await()
            return ApiResult.Success(listOf(MyFamily(id, "Family", FamilyRole.MEMBER)))
        }
    }

    private fun vm(
        sharing: LocationSharingController,
        families: Families = Families(),
        places: FakePlacesRepository = FakePlacesRepository(),
    ) = HomeViewModel(mockk(relaxed = true), sharing, BackgroundSharing(sharing), families, places)

    @Test fun offlineRefreshUsesCachedFamilyWithoutLoadingMembersAndRetryCanReturnEmpty() = runTest {
        val places = FakePlacesRepository()
        val school = places.addSchool()
        val vm = vm(controller(), places = places)
        vm.savedPlaces.test {
            assertEquals(MapPlacesState.Loading, awaitItem())
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Content(listOf(school)), awaitItem())
            places.loadError = ApiError.Network
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Loading, awaitItem())
            assertEquals(MapPlacesState.Failure(listOf(school)), awaitItem())
            places.loadError = null
            places.places = emptyList()
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Loading, awaitItem())
            assertEquals(MapPlacesState.Content(emptyList()), awaitItem())
        }
    }

    @Test fun overlappingRefreshKeepsLastCompletedMarkersWhenOffline() = runTest {
        val families = Families()
        val places = FakePlacesRepository()
        val school = places.addSchool()
        val vm = vm(controller(), families, places)
        vm.savedPlaces.test {
            assertEquals(MapPlacesState.Loading, awaitItem())
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Content(listOf(school)), awaitItem())

            families.pending = CompletableDeferred()
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Loading, awaitItem())

            families.pending = null
            places.loadError = ApiError.Network
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Failure(listOf(school)), awaitItem())
        }
    }

    @Test fun failedRefreshAfterFamilySwitchHidesPreviousMarkers() = runTest {
        val families = Families()
        val places = FakePlacesRepository()
        places.addSchool()
        val vm = vm(controller(), families, places)
        vm.savedPlaces.test {
            awaitItem()
            vm.refreshPlaces()
            runCurrent()
            assertTrue(awaitItem().places.isNotEmpty())
            families.id = "another"
            places.loadError = ApiError.Network
            vm.refreshPlaces()
            runCurrent()
            assertEquals(MapPlacesState.Loading, awaitItem())
            assertEquals(MapPlacesState.Failure(emptyList()), awaitItem())
        }
    }


    private val LocationSharingController.active get() = state.value as LocationSharingState.Active

    private class MutableTestClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant() = now
    }

    @Test fun aFixCentersTheMapOncePerLocationRequest() = runTest(dispatcher) {
        val vm = vm(controller())
        assertFalse(vm.takeCenterOnFix())

        vm.getCurrentLocation(precise = true)
        runCurrent()

        assertTrue(vm.takeCenterOnFix())
        assertFalse(vm.takeCenterOnFix())
    }

    @Test fun aLateFixDoesNotMoveTheMapAwayFromAChosenPlace() = runTest(dispatcher) {
        val vm = vm(controller())
        vm.getCurrentLocation(precise = true)
        vm.keepCamera()
        runCurrent()
        assertFalse(vm.takeCenterOnFix())

        vm.turnOffLocation()
        vm.getCurrentLocation(precise = true)
        runCurrent()
        assertTrue(vm.takeCenterOnFix())
    }

    @Test fun stopSharingStopsShareAndReportsStopped() = runTest(dispatcher) {
        val sharing = controller()
        assertEquals(StartShareResult.Started, sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true))
        val vm = vm(sharing)
        vm.shareMessage.test {
            assertNull(awaitItem())
            vm.stopSharing()
            runCurrent()
            assertEquals(UiText(R.string.share_stopped_toast), awaitItem())
        }
        assertEquals(listOf("share-1"), shares.stops)
        assertEquals(LocationSharingState.Inactive, sharing.state.value)
    }

    @Test fun turnOffLocationWhileStartingStopsTheShareInsteadOfPublishing() = runTest(dispatcher) {
        val created = CompletableDeferred<ApiResult<ActiveShare>>()
        shares.createResult = { created.await() }
        val sharing = controller()
        val vm = vm(sharing)
        val start = async { sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true) }
        runCurrent()
        assertTrue(sharing.state.value is LocationSharingState.Starting)

        vm.turnOffLocation()
        created.complete(ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)))

        assertEquals(StartShareResult.ShareEnded, start.await())
        assertTrue(shares.publishes.isEmpty())
        assertEquals(listOf("share-1"), shares.stops)
        assertEquals(LocationSharingState.Inactive, sharing.state.value)
    }

    @Test fun stopFailureKeepsShareAndAsksToRetry() = runTest(dispatcher) {
        val sharing = controller()
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        shares.stopResult = { ApiResult.Failure(ApiError.Network) }
        val vm = vm(sharing)
        vm.stopSharing()
        runCurrent()
        assertEquals(UiText(R.string.share_stop_failed), vm.shareMessage.value)
        assertEquals("share-1", sharing.active.shareId)
    }

    @Test fun expiredSessionWhileStoppingShowsTheStopSessionMessage() = runTest(dispatcher) {
        val sharing = controller()
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        shares.stopResult = { ApiResult.Failure(ApiError.Unauthorized) }
        val vm = vm(sharing)

        vm.stopSharing()
        runCurrent()

        assertEquals(UiText(R.string.share_stop_unauthorized), vm.shareMessage.value)
        assertEquals(com.familyconnect.app.core.location.PublishErrorKind.Unauthorized, sharing.active.stopError)
    }

    @Test fun retryPendingSampleResendsStoredSampleWithoutGps() = runTest(dispatcher) {
        val sharing = controller()
        shares.publishResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(
            StartShareResult.StartedWithPublishError,
            sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true),
        )
        val pending = sharing.active.pendingSample!!
        shares.publishResult = { ApiResult.Success(Unit) }
        val vm = vm(sharing)
        vm.shareMessage.test {
            assertNull(awaitItem())
            vm.retryPendingSample(hasPermission = true, precise = true)
            runCurrent()
            assertEquals(UiText(R.string.share_location_sent), awaitItem())
        }
        assertEquals(1, fixes.calls)
        assertEquals(pending.sampleId, shares.publishes.last().second.sampleId)
        assertNull(sharing.active.pendingSample)
    }

    @Test fun retryFailureShowsPublishMessageAndKeepsSample() = runTest(dispatcher) {
        val sharing = controller()
        shares.publishResult = { ApiResult.Failure(ApiError.Network) }
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        val vm = vm(sharing)
        vm.retryPendingSample(hasPermission = true, precise = true)
        runCurrent()
        assertEquals(UiText(R.string.warning_uncertain_publish), vm.shareMessage.value)
        assertEquals(2, shares.publishes.size)
        assertTrue(sharing.active.pendingSample != null)
        vm.clearShareMessage()
        assertNull(vm.shareMessage.value)
    }

    @Test fun fixFailureShowsTheGenericLocationWarningInsteadOfExceptionText() = runTest(dispatcher) {
        shares.publishResult = { ApiResult.Failure(ApiError.Network) }
        val sharing = controller()
        assertEquals(
            StartShareResult.StartedWithPublishError,
            sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true),
        )
        clock.now = clock.now.plusSeconds(180)
        fixes.fix = { throw IllegalStateException("private location source detail") }
        val vm = vm(sharing)

        vm.shareMessage.test {
            assertNull(awaitItem())
            vm.retryPendingSample(hasPermission = true, precise = true)
            runCurrent()
            assertEquals(UiText(R.string.warning_location_unavailable), awaitItem())
        }
        assertEquals(com.familyconnect.app.core.location.PublishErrorKind.LocationUnavailable, sharing.active.publishError)
        assertEquals("Unable to get your location.", sharing.active.warningMessage)
    }

    @Test fun retryAfterPermissionLossStopsInsteadOfSendingTheStoredSample() = runTest(dispatcher) {
        shares.publishResult = { ApiResult.Failure(ApiError.Network) }
        val sharing = controller()
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        shares.publishResult = { ApiResult.Success(Unit) }
        val vm = vm(sharing)

        vm.retryPendingSample(hasPermission = false, precise = false)
        runCurrent()

        assertEquals(com.familyconnect.app.core.location.PERMISSION_LOST_MESSAGE, vm.shareMessage.value)
        assertEquals(1, shares.publishes.size)
        assertEquals(1, fixes.calls)
        assertEquals(listOf("share-1"), shares.stops)
        assertEquals(LocationSharingState.Inactive, sharing.state.value)
    }

    @Test fun retryWithoutPendingSampleDoesNothing() = runTest(dispatcher) {
        val sharing = controller()
        sharing.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        val vm = vm(sharing)
        vm.retryPendingSample(hasPermission = true, precise = true)
        runCurrent()
        assertEquals(1, shares.publishes.size)
        assertNull(vm.shareMessage.value)
    }
}
