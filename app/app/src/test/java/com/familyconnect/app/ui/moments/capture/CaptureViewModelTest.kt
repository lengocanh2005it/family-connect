package com.familyconnect.app.ui.moments.capture

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.CapturePhotoStore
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-02T08:00:00Z"), ZoneOffset.UTC)
    private val fix = LocationFix(10.7769, 106.7009, 12f)

    private class FakePhotoStore : CapturePhotoStore {
        var created = 0
        val deleted = mutableListOf<String>()
        override fun newPhoto() = "content://test/photo${++created}.jpg"
        override fun delete(uri: String) { deleted += uri }
    }

    private class FakeLocation(var result: suspend (Boolean) -> LocationFix) : LocationFixSource {
        val calls = mutableListOf<Boolean>()
        override suspend fun current(precise: Boolean): LocationFix { calls += precise; return result(precise) }
    }

    private val store = FakePhotoStore()
    private val location = FakeLocation { fix }

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = CaptureViewModel(saved, store, location, clock)

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }

    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun locationIsOffByDefaultAndPhotoHasNoPlace() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(PlaceState.Off, vm.state.value.place)
        val uri = vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        advanceUntilIdle()
        assertEquals(CapturedPhoto(uri!!, clock.millis()), vm.state.value.photo)
        assertEquals(PlaceState.Off, vm.state.value.place)
        assertTrue(location.calls.isEmpty())
    }

    @Test
    fun enablingBeforeShutterAttachesFixAfterPhotoIsTaken() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            assertEquals(PlaceState.Off, awaitItem().place)
            vm.enableLocation(precise = false)
            assertEquals(PlaceState.Waiting, awaitItem().place)
            vm.preparePhoto()
            vm.onPhotoResult(saved = true)
            val locating = awaitItem()
            assertNotNull(locating.photo)
            assertEquals(PlaceState.Locating, locating.place)
            assertEquals(PlaceState.Attached(fix, precise = false), awaitItem().place)
        }
        assertEquals(listOf(false), location.calls)
    }

    @Test
    fun cancelledCameraKeepsPreviousPhotoAndDeletesEmptyFile() = runTest(dispatcher) {
        val vm = viewModel()
        val first = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        val second = vm.preparePhoto()!!
        vm.onPhotoResult(saved = false)
        assertEquals(first, vm.state.value.photo?.uri)
        assertEquals(listOf(second), store.deleted)
    }

    @Test
    fun retakeReplacesAndDeletesOldPhoto() = runTest(dispatcher) {
        val vm = viewModel()
        val first = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        val second = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        assertEquals(second, vm.state.value.photo?.uri)
        assertEquals(listOf(first), store.deleted)
    }

    @Test
    fun locationTimeoutFailsAndRetrySucceeds() = runTest(dispatcher) {
        val never = CompletableDeferred<LocationFix>()
        location.result = { never.await() }
        val vm = viewModel()
        vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        vm.enableLocation(precise = true)
        advanceTimeBy(15_001)
        assertTrue(vm.state.value.place is PlaceState.Failed)

        location.result = { fix }
        vm.retryLocation()
        advanceUntilIdle()
        assertEquals(PlaceState.Attached(fix, precise = true), vm.state.value.place)
    }

    @Test
    fun locationErrorShowsFailedState() = runTest(dispatcher) {
        location.result = { error("GPS off") }
        val vm = viewModel()
        vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        vm.enableLocation(precise = true)
        advanceUntilIdle()
        assertTrue(vm.state.value.place is PlaceState.Failed)
    }

    @Test
    fun deniedPermissionTurnsLocationOffWithMessage() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onLocationDenied()
        assertEquals(PlaceState.Off, vm.state.value.place)
        assertNotNull(vm.state.value.message)
    }

    @Test
    fun disablingRemovesAttachedPlace() = runTest(dispatcher) {
        val vm = viewModel()
        vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        vm.enableLocation(precise = true)
        advanceUntilIdle()
        vm.disableLocation()
        assertEquals(PlaceState.Off, vm.state.value.place)
    }

    @Test
    fun discardDeletesPhotoAndKeepsLocationChoice() = runTest(dispatcher) {
        val vm = viewModel()
        val uri = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        vm.enableLocation(precise = true)
        advanceUntilIdle()
        vm.discardPhoto()
        assertNull(vm.state.value.photo)
        assertEquals(PlaceState.Waiting, vm.state.value.place)
        assertEquals(listOf(uri), store.deleted)
    }

    @Test
    fun cameraUnavailableDeletesPendingFileAndShowsMessage() = runTest(dispatcher) {
        val vm = viewModel()
        val uri = vm.preparePhoto()!!
        vm.onCameraUnavailable()
        assertEquals(listOf(uri), store.deleted)
        assertNotNull(vm.state.value.message)
        vm.onPhotoResult(saved = true) // late result is ignored
        assertNull(vm.state.value.photo)
    }

    @Test
    fun captionIsCappedAndKeptWhenPhotoIsDiscarded() = runTest(dispatcher) {
        val vm = viewModel()
        vm.updateCaption("a".repeat(CAPTION_MAX_LENGTH + 20))
        assertEquals(CAPTION_MAX_LENGTH, vm.state.value.caption.length)
        vm.updateCaption("Dinner at grandma's")
        vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        vm.discardPhoto()
        assertEquals("Dinner at grandma's", vm.state.value.caption)
    }

    @Test
    fun photoAndAttachedPlaceSurviveProcessRecreation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.updateCaption("Beach day")
        vm.preparePhoto()
        vm.onPhotoResult(saved = true)
        vm.enableLocation(precise = true)
        advanceUntilIdle()
        val restored = viewModel(saved)
        assertEquals("Beach day", restored.state.value.caption)
        assertEquals(vm.state.value.photo, restored.state.value.photo)
        assertEquals(PlaceState.Attached(fix, precise = true), restored.state.value.place)
    }
}
