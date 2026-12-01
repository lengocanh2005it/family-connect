package com.familyconnect.app.ui.home

import android.location.Location
import app.cash.turbine.test
import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.ConnectivityMonitor
import com.familyconnect.app.core.device.LocationPermissionLevel
import com.familyconnect.app.core.device.LocationPermissionProvider
import com.familyconnect.app.core.device.LocationServicesMonitor
import com.familyconnect.app.core.location.CurrentLocationSource
import com.familyconnect.app.core.location.LocationRecovery
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.testing.FakeShareSessionRepository
import java.time.Instant
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Permission revoke recovery and location edge cases (#50, T04). Fakes for every device input. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private var permission = LocationPermissionLevel.PRECISE
    private val locationOn = MutableStateFlow(true)
    private val network = MutableStateFlow(Connectivity(online = true, airplaneMode = false))
    private val fix = mockk<Location>(relaxed = true)

    /** Records every request; a request completes only when the test completes [pending]. */
    private inner class FakeSource : CurrentLocationSource {
        val requests = mutableListOf<Boolean>()
        var pending = CompletableDeferred<Location>()
        override suspend fun currentLocation(precise: Boolean): Location {
            requests += precise
            return pending.await()
        }
    }

    private val source = FakeSource()
    private val sessions = FakeShareSessionRepository()
    private val share = ActiveShare("share-1", "u1", "family-1", Instant.parse("2026-12-01T11:00:00Z"))

    private fun viewModel() = HomeViewModel(
        locationSource = source,
        permissionProvider = object : LocationPermissionProvider { override fun current() = permission },
        locationServices = object : LocationServicesMonitor { override val enabled = locationOn },
        connectivity = object : ConnectivityMonitor { override val state = network },
        sessions = sessions,
    )

    private fun HomeViewModel.revoke(level: LocationPermissionLevel) {
        permission = level
        refreshLocationPermission()
    }

    @Test fun revokedPermissionStopsCollectingAndShowsRecovery() = runTest(dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.getCurrentLocation(precise = true)
        runCurrent()
        assertEquals(listOf(true), source.requests)

        vm.revoke(LocationPermissionLevel.DENIED)
        runCurrent()

        // T04: the in-flight request is cancelled, nothing new is requested, no position is kept.
        source.pending.complete(fix)
        runCurrent()
        assertNull(vm.location.value)
        assertFalse(vm.isLocationEnabled.value)
        assertEquals(LocationRecovery.PERMISSION_REVOKED, vm.recovery.value)
        network.value = Connectivity(online = false, airplaneMode = false)
        runCurrent()
        assertEquals(listOf(true), source.requests)
    }

    @Test fun restoredPermissionResumesWithoutATap() = runTest(dispatcher) {
        val vm = viewModel()
        vm.getCurrentLocation(precise = true)
        source.pending.complete(fix)
        runCurrent()
        vm.revoke(LocationPermissionLevel.DENIED)
        runCurrent()

        source.pending = CompletableDeferred(fix)
        vm.revoke(LocationPermissionLevel.PRECISE)
        runCurrent()

        assertEquals(listOf(true, true), source.requests)
        assertSame(fix, vm.location.value)
        assertTrue(vm.isLocationEnabled.value)
        assertNull(vm.recovery.value)
    }

    @Test fun downgradeToApproximateKeepsGoingWithACoarseFix() = runTest(dispatcher) {
        val vm = viewModel()
        vm.getCurrentLocation(precise = true)
        source.pending.complete(fix)
        runCurrent()

        source.pending = CompletableDeferred(fix)
        vm.revoke(LocationPermissionLevel.APPROXIMATE)
        runCurrent()

        assertEquals(listOf(true, false), source.requests)
        assertTrue(vm.isLocationEnabled.value)
        assertEquals(LocationRecovery.APPROXIMATE_ONLY, vm.recovery.value)
    }

    @Test fun locationSettingOffPausesAndOnResumes() = runTest(dispatcher) {
        val vm = viewModel()
        vm.recovery.test {
            assertNull(awaitItem())
            vm.getCurrentLocation(precise = true)
            source.pending.complete(fix)
            runCurrent()

            locationOn.value = false
            runCurrent()
            assertEquals(LocationRecovery.LOCATION_OFF, awaitItem())
            assertNull(vm.location.value)

            source.pending = CompletableDeferred(fix)
            locationOn.value = true
            runCurrent()
            assertNull(awaitItem())
            assertEquals(listOf(true, true), source.requests)
            assertSame(fix, vm.location.value)
        }
    }

    @Test fun airplaneModeAndOfflineKeepTheFixButSaySo() = runTest(dispatcher) {
        val vm = viewModel()
        vm.getCurrentLocation(precise = true)
        source.pending.complete(fix)
        runCurrent()

        network.value = Connectivity(online = false, airplaneMode = true)
        runCurrent()
        assertEquals(LocationRecovery.AIRPLANE_MODE, vm.recovery.value)
        assertSame(fix, vm.location.value)

        network.value = Connectivity(online = false, airplaneMode = false)
        runCurrent()
        assertEquals(LocationRecovery.OFFLINE, vm.recovery.value)

        network.value = Connectivity(online = true, airplaneMode = false)
        runCurrent()
        assertNull(vm.recovery.value)
        assertEquals(listOf(true), source.requests)
    }

    @Test fun userTurningLocationOffIsNotRecoveredAutomatically() = runTest(dispatcher) {
        val vm = viewModel()
        vm.getCurrentLocation(precise = true)
        source.pending.complete(fix)
        runCurrent()
        vm.turnOffLocation()

        vm.revoke(LocationPermissionLevel.DENIED)
        runCurrent()
        vm.revoke(LocationPermissionLevel.PRECISE)
        locationOn.value = false
        locationOn.value = true
        runCurrent()

        assertEquals(listOf(true), source.requests)
        assertNull(vm.recovery.value)
        assertFalse(vm.isLocationEnabled.value)
    }

    @Test fun nothingHappensBeforeTheUserTurnsLocationOn() = runTest(dispatcher) {
        permission = LocationPermissionLevel.DENIED
        val vm = viewModel()
        locationOn.value = false
        runCurrent()
        assertNull(vm.recovery.value)
        assertTrue(source.requests.isEmpty())
    }

    // ── #189 stop path: losing location ends an active share (T04) ──────────────────────────

    @Test fun revokedPermissionStopsTheActiveShareEvenWithTheMapLocationOff() = runTest(dispatcher) {
        sessions.activeShare.value = share
        val vm = viewModel()
        vm.sharingStopped.test {
            assertNull(awaitItem())
            runCurrent()
            assertEquals(0, sessions.stopCalls)

            vm.revoke(LocationPermissionLevel.DENIED)
            runCurrent()

            assertEquals(1, sessions.stopCalls)
            assertNull(sessions.activeShare.value)
            assertEquals(LocationRecovery.PERMISSION_REVOKED, awaitItem())
            vm.sharingStoppedShown()
            assertNull(awaitItem())
        }
        // Never resumed automatically.
        vm.revoke(LocationPermissionLevel.PRECISE)
        runCurrent()
        assertNull(sessions.activeShare.value)
        assertTrue(sessions.startCalls.isEmpty())
    }

    @Test fun locationSettingOffStopsTheActiveShare() = runTest(dispatcher) {
        sessions.activeShare.value = share
        val vm = viewModel()
        runCurrent()
        locationOn.value = false
        runCurrent()
        assertEquals(1, sessions.stopCalls)
        assertEquals(LocationRecovery.LOCATION_OFF, vm.sharingStopped.value)
    }

    @Test fun approximateOrOfflineKeepTheShareRunning() = runTest(dispatcher) {
        sessions.activeShare.value = share
        val vm = viewModel()
        vm.revoke(LocationPermissionLevel.APPROXIMATE)
        network.value = Connectivity(online = false, airplaneMode = true)
        runCurrent()
        assertEquals(0, sessions.stopCalls)
        assertEquals(share, sessions.activeShare.value)
    }

    @Test fun aShareStartedWhileLocationIsOffIsStoppedAndAFailedStopIsRetried() = runTest(dispatcher) {
        locationOn.value = false
        sessions.stopResult = { ApiResult.Failure(ApiError.Network) }
        val vm = viewModel()
        runCurrent()
        sessions.activeShare.value = share
        runCurrent()
        assertEquals(1, sessions.stopCalls)
        assertEquals(share, sessions.activeShare.value)
        assertNull(vm.sharingStopped.value)

        sessions.stopResult = { ApiResult.Success(Unit) }
        network.value = Connectivity(online = false, airplaneMode = false) // any device change retries
        runCurrent()
        assertEquals(2, sessions.stopCalls)
        assertNull(sessions.activeShare.value)
        assertEquals(LocationRecovery.LOCATION_OFF, vm.sharingStopped.value)
    }
}
