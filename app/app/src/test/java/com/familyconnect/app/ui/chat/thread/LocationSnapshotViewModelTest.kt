package com.familyconnect.app.ui.chat.thread

import app.cash.turbine.test
import com.familyconnect.app.core.location.CurrentLocation
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.model.ChatLocation
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class LocationSnapshotViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val t0 = Instant.parse("2026-12-01T09:00:00Z")
    // Synthetic coordinates only.
    private val fix = LocationFix(10.0, 106.0, 12.0, t0)
    private val calls = mutableListOf<Boolean>()
    private var answer: suspend (Boolean) -> LocationFix = { fix }
    private val source = CurrentLocation { precise -> calls += precise; answer(precise) }
    private fun vm(now: Instant = t0.plusSeconds(5)) = LocationSnapshotViewModel(source, Clock.fixed(now, ZoneOffset.UTC))

    @Test fun takesOneFixAndPreviewsItBeforeSending() = runTest(dispatcher) {
        val vm = vm()
        vm.state.test {
            assertEquals(SnapshotUiState.Idle, awaitItem())
            vm.locate(precise = true)
            assertEquals(SnapshotUiState.Locating, awaitItem())
            assertEquals(SnapshotUiState.Preview(ChatLocation(10.0, 106.0, 12.0, t0), precise = true), awaitItem())
        }
        assertEquals("one fix, no tracking", listOf(true), calls)
    }

    @Test fun confirmHandsOverTheSnapshotOnceAndCloses() = runTest(dispatcher) {
        val vm = vm()
        vm.locate(precise = false)
        advanceUntilIdle()
        assertEquals(ChatLocation(10.0, 106.0, 12.0, t0), vm.confirm())
        assertEquals(SnapshotUiState.Idle, vm.state.value)
        assertNull("nothing to send twice", vm.confirm())
        assertEquals(listOf(false), calls)
    }

    @Test fun aPreviewLeftOpenTooLongIsNotSent() = runTest(dispatcher) {
        val vm = vm(now = t0.plus(LocationSnapshotViewModel.MAX_AGE).plusSeconds(1))
        vm.locate(precise = true)
        advanceUntilIdle()
        assertNull(vm.confirm())
        assertTrue(vm.state.value is SnapshotUiState.Failed)
    }

    @Test fun noFixOrAnInvalidOneFailsWithAMessage() = runTest(dispatcher) {
        answer = { throw IllegalStateException("No location fix was returned.") }
        val vm = vm()
        vm.locate(precise = true)
        advanceUntilIdle()
        assertTrue(vm.state.value is SnapshotUiState.Failed)

        answer = { LocationFix(Double.NaN, 106.0, 12.0, t0) }
        vm.locate(precise = true)
        advanceUntilIdle()
        assertTrue(vm.state.value is SnapshotUiState.Failed)
    }

    @Test fun aFixThatNeverComesTimesOut() = runTest(dispatcher) {
        answer = { CompletableDeferred<LocationFix>().await() }
        val vm = vm()
        vm.locate(precise = true)
        advanceTimeBy(LocationSnapshotViewModel.FIX_TIMEOUT_MS + 1)
        advanceUntilIdle()
        assertTrue(vm.state.value is SnapshotUiState.Failed)
    }

    @Test fun dismissStopsTheFixAndSendsNothing() = runTest(dispatcher) {
        val pending = CompletableDeferred<LocationFix>()
        answer = { pending.await() }
        val vm = vm()
        vm.locate(precise = true)
        advanceUntilIdle()
        vm.dismiss()
        pending.complete(fix)
        advanceUntilIdle()
        assertEquals(SnapshotUiState.Idle, vm.state.value)
        assertNull(vm.confirm())
    }

    @Test fun aDeniedPermissionIsExplained() = runTest(dispatcher) {
        val vm = vm()
        vm.permissionDenied(permanently = true)
        assertEquals(SnapshotUiState.PermissionDenied(permanently = true), vm.state.value)
        assertEquals("no fix without permission", emptyList<Boolean>(), calls)
    }
}
