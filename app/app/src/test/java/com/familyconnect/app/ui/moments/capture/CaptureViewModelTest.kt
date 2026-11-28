package com.familyconnect.app.ui.moments.capture

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.testing.nextTestText
import io.mockk.mockk
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CaptureViewModelTest {
    @Test
    fun cancellingWithoutPhotoEmitsErrorAndCanClearItForRetry() = runTest {
        val vm = CaptureViewModel(SavedStateHandle())
        vm.cameraError.test {
            assertNull(awaitItem())
            vm.capture(null)
            assertTrue(requireNotNull(awaitItem()).isNotBlank())
            assertNull(vm.capturedPhoto)
            vm.setCameraError(null)
            assertNull(awaitItem())
        }
    }

    @Test
    fun cancelledRetakeKeepsPhotoAndSuccessfulRetakeReplacesIt() {
        val vm = CaptureViewModel(SavedStateHandle())
        val original = mockk<Bitmap>(name = "originalPhoto")
        val replacement = mockk<Bitmap>(name = "replacementPhoto")
        vm.capture(original)
        vm.capture(null)
        assertSame(original, vm.capturedPhoto)
        assertNull(vm.cameraError.value)
        vm.capture(replacement)
        assertSame(replacement, vm.capturedPhoto)
        vm.discardPhoto()
        assertNull(vm.capturedPhoto)
        vm.discardPhoto()
        assertNull(vm.capturedPhoto)
    }

    @Test
    fun captionHandlesEmptyUnicodeAndBoundaryLengthsWithoutChangingOtherInputs() {
        val random = Random(1208)
        val vm = CaptureViewModel(SavedStateHandle())
        vm.selectAudience("friends")
        vm.setAttachPlace(true)
        val lengths = listOf(0, 1, 999, 1000, 1001, 2000) + List(50) { random.nextInt(2500) }
        for (length in lengths) {
            val text = random.nextTestText(length)
            vm.updateCaption(text)
            val actual = vm.caption.value
            assertEquals("seed=1208 inputLength=$length", minOf(length, 1000), actual.length)
            assertTrue(text.startsWith(actual))
            if (length <= 1000) assertEquals(text, actual)
            assertEquals("friends", vm.audienceId.value)
            assertTrue(vm.attachPlace.value)
        }
    }

    @Test
    fun audienceAndLocationEmitChangesIndependently() = runTest {
        val vm = CaptureViewModel(SavedStateHandle())
        vm.audienceId.test {
            assertEquals("", awaitItem())
            for (recipient in vm.conversations.shuffled(Random(1209))) {
                vm.selectAudience(recipient.id)
                assertEquals(recipient.id, awaitItem())
                assertFalse(vm.attachPlace.value)
            }
            vm.selectAudience(vm.audienceId.value)
            expectNoEvents()
        }
        val selectedAudience = vm.audienceId.value
        vm.attachPlace.test {
            assertFalse(awaitItem())
            vm.setAttachPlace(true)
            assertTrue(awaitItem())
            vm.setAttachPlace(true)
            expectNoEvents()
            vm.setAttachPlace(false)
            assertFalse(awaitItem())
        }
        assertEquals(selectedAudience, vm.audienceId.value)
    }

    @Test
    fun recreationRetainsFormButDoesNotPersistBitmap() {
        val state = SavedStateHandle()
        val vm = CaptureViewModel(state)
        val photo = mockk<Bitmap>()
        val caption = Random(1210).nextTestText(80)
        vm.updateCaption(caption)
        vm.selectAudience("project")
        vm.setAttachPlace(true)
        vm.capture(photo)

        val restored = CaptureViewModel(state)
        assertEquals(caption, restored.caption.value)
        assertEquals("project", restored.audienceId.value)
        assertTrue(restored.attachPlace.value)
        assertNull(restored.capturedPhoto)
        assertSame(photo, vm.capturedPhoto)
        assertFalse(state.contains("capturedPhoto"))
        assertTrue(state.keys().none { state.get<Any?>(it) is Bitmap })
    }

    @Test
    fun discardingPhotoDoesNotClearCaptionAudienceOrLocation() {
        val vm = CaptureViewModel(SavedStateHandle())
        vm.updateCaption("Lorem ipsum")
        vm.selectAudience("friends")
        vm.setAttachPlace(true)
        vm.capture(mockk<Bitmap>())
        vm.discardPhoto()

        assertNull(vm.capturedPhoto)
        assertEquals("Lorem ipsum", vm.caption.value)
        assertEquals("friends", vm.audienceId.value)
        assertTrue(vm.attachPlace.value)
    }
}
