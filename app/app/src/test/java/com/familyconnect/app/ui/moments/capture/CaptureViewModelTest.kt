package com.familyconnect.app.ui.moments.capture

import app.cash.turbine.test
import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MomentPlaceDto
import com.familyconnect.app.dto.UpdateMomentRequest
import com.familyconnect.app.testing.FakeMomentsRepository
import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.moment
import com.familyconnect.app.testing.InMemoryDraftDao
import com.familyconnect.app.testing.TestMomentsOutbox
import com.familyconnect.app.testing.OFFLINE
import com.familyconnect.app.testing.testDrafts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeMomentsRepository()
    private val savedState = SavedStateHandle(mapOf(CaptureViewModel.FAMILY_ID to "family-1"))
    /** The drafts table; it outlives each ViewModel, as Room outlives the process. */
    private val draftRows = InMemoryDraftDao()
    @get:Rule val tmp = TemporaryFolder()
    private val outbox by lazy { TestMomentsOutbox(repository, tmp.root, dispatcher) }
    private fun vm(state: SavedStateHandle = savedState) = CaptureViewModel(state, repository, testDrafts(draftRows), outbox.moments)
    private val photo = byteArrayOf(1, 2, 3)

    @Test fun postUploadsEachPhotoThenCreatesWithCaptionAndTypedPlace() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo, photo))
        vm.updateCaption("  Breakfast  ")
        vm.updatePlace("Da Lat")
        vm.state.test {
            awaitItem()
            vm.post()
            assertEquals(PostStatus.Posting, awaitItem().status)
            advanceUntilIdle()
            assertEquals(PostStatus.Posted, expectMostRecentItem().status)
        }
        val request = repository.creates.single()
        assertEquals(listOf("media-1", "media-2"), request.mediaIds)
        assertEquals("Breakfast", request.caption)
        // Only the typed label: no coordinates are attached (F13).
        assertEquals(MomentPlaceDto("Da Lat", null, null), request.place)
    }

    @Test fun noPlaceAndBlankCaptionAreSentAsNull() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo))
        vm.post()
        advanceUntilIdle()
        assertNull(repository.creates.single().place)
        assertNull(repository.creates.single().caption)
    }

    @Test fun cannotPostWithoutPhotosOrTwiceAtOnce() = runTest(dispatcher) {
        val vm = vm()
        vm.post()
        vm.addPhotos(listOf(photo))
        vm.post()
        vm.post()
        advanceUntilIdle()
        assertEquals(1, repository.creates.size)
    }

    @Test fun retryAfterCreateFailsReusesRequestIdAndDoesNotUploadAgain() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo))
        repository.createResult = { ApiResult.Failure(ApiError.Unexpected(503, "UNAVAILABLE")) }
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Failed("Not posted. Tap Post to retry."), vm.state.value.status)
        repository.createResult = { ApiResult.Success(com.familyconnect.app.testing.moment("new")) }
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Posted, vm.state.value.status)
        assertEquals(1, repository.uploads.size)
        assertEquals(1, repository.creates.map { it.requestId }.distinct().size)
        assertEquals(2, repository.creates.size)
    }

    @Test fun retryAfterUploadFailsUploadsOnlyTheMissingPhoto() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo, photo))
        repository.uploadResults += ApiResult.Success("media-a")
        repository.uploadResults += ApiResult.Failure(ApiError.Unexpected(413, "PAYLOAD_TOO_LARGE"))
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Failed("A photo is too large."), vm.state.value.status)
        assertEquals(0, repository.creates.size)
        vm.post()
        advanceUntilIdle()
        assertEquals(3, repository.uploads.size)
        assertEquals(listOf("media-a", "media-3"), repository.creates.single().mediaIds)
    }

    @Test fun changingPhotosAfterAFailureStartsANewRequest() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo))
        repository.createResult = { ApiResult.Failure(ApiError.Unexpected(503, "UNAVAILABLE")) }
        vm.post()
        advanceUntilIdle()
        vm.addPhotos(listOf(photo))
        vm.post()
        advanceUntilIdle()
        assertEquals(2, repository.creates.map { it.requestId }.distinct().size)
    }

    @Test fun atMostTenPhotosAndUnusablePhotosAreSkipped() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(List(9) { photo })
        vm.addPhotos(listOf(ByteArray(0), photo, photo))
        assertEquals(10, vm.state.value.photos.size)
        assertEquals("Some photos could not be used.", vm.state.value.notice)
        vm.removePhoto(vm.state.value.photos.first().key)
        assertEquals(9, vm.state.value.photos.size)
    }

    @Test fun withoutAFamilyArgumentItUsesTheCallersFamily() = runTest(dispatcher) {
        repository.context = ApiResult.Success(null)
        val vm = vm(SavedStateHandle())
        vm.addPhotos(listOf(photo))
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Failed("Join a family to post a moment."), vm.state.value.status)
        assertFalse(repository.uploads.isNotEmpty())
    }

    // F21 drafts (W3-H2)

    @Test fun captionDraftIsRestoredAfterTheAppIsKilledButNotThePlace() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.updateCaption("Sunset at the beach")
        vm.updatePlace("Da Lat")
        advanceUntilIdle()

        // A killed process loses the SavedStateHandle and the ViewModel; only the drafts table is left.
        val restored = vm(SavedStateHandle())
        advanceUntilIdle()
        assertEquals("Sunset at the beach", restored.state.value.caption)
        assertEquals("a draft never shares a place by itself", "", restored.state.value.placeLabel)
    }

    @Test fun postingForgetsTheCaptionDraft() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.addPhotos(listOf(photo))
        vm.updateCaption("Posted already")
        advanceUntilIdle()
        vm.post()
        advanceUntilIdle()

        assertEquals(PostStatus.Posted, vm.state.value.status)
        assertEquals(emptyMap<String, String>(), draftRows.rows)
    }

    // Offline posting through the outbox (#41)

    @Test fun offlineAtCreateQueuesTheMomentAndPostsItOnceOnlineWithTheSameRequestId() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.addPhotos(listOf(photo))
        vm.updateCaption("Picnic")
        outbox.online = false
        repository.createResult = { OFFLINE }
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Queued, vm.state.value.status)
        assertEquals("the caption draft is not kept twice", emptyMap<String, String>(), draftRows.rows)
        val firstTry = repository.creates.single()

        repository.createResult = { ApiResult.Success(com.familyconnect.app.testing.moment("new")) }
        outbox.reconnect()
        advanceUntilIdle()

        assertEquals(1, repository.uploads.size)
        val sent = repository.creates.last()
        assertEquals(firstTry.requestId, sent.requestId)
        assertEquals(firstTry.mediaIds, sent.mediaIds)
        assertEquals("Picnic", sent.caption)
        assertTrue(outbox.dao.rows.value.isEmpty())
    }

    @Test fun offlineAtUploadQueuesThePhotosNotUploadedYet() = runTest(dispatcher) {
        val vm = vm()
        vm.addPhotos(listOf(photo, byteArrayOf(4, 5)))
        repository.uploadResults += ApiResult.Success("media-a")
        repository.uploadResults += OFFLINE
        outbox.online = false
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Queued, vm.state.value.status)
        assertTrue(repository.creates.isEmpty())

        outbox.reconnect()
        advanceUntilIdle()

        // The first photo is not uploaded again; the second one is read back from the outbox file.
        assertEquals(3, repository.uploads.size)
        assertEquals(listOf(4.toByte(), 5.toByte()), repository.uploads.last().toList())
        assertEquals(listOf("media-a", "media-3"), repository.creates.single().mediaIds)
        assertTrue("the outbox files are deleted once sent", tmp.root.listFiles().orEmpty().isEmpty())
    }

    private val place = MomentPlaceDto("Da Lat", 11.94, 108.44)
    private fun editState() = SavedStateHandle(mapOf(CaptureViewModel.FAMILY_ID to "family-1", CaptureViewModel.MOMENT_ID to "m1"))

    @Test fun editFillsTheFormAndSavesCaptionAndPlaceWithoutPhotos() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1", authorId = ME).copy(place = place))
        val vm = vm(editState())
        advanceUntilIdle()
        assertEquals("caption m1", vm.state.value.caption)
        assertEquals("Da Lat", vm.state.value.placeLabel)
        assertTrue(vm.state.value.canPost)
        vm.updateCaption("  Sunrise  ")
        vm.updatePlace("Hoi An")
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Posted, vm.state.value.status)
        assertEquals("m1" to UpdateMomentRequest("Sunrise", MomentPlaceDto("Hoi An", null, null)), repository.edits.single())
        assertTrue("an edit never creates a moment", repository.creates.isEmpty())
    }

    @Test fun anUnchangedPlaceKeepsItsCoordinatesAndBlanksRemoveFields() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1", authorId = ME).copy(place = place))
        val vm = vm(editState())
        advanceUntilIdle()
        vm.post()
        advanceUntilIdle()
        assertEquals(UpdateMomentRequest("caption m1", place), repository.edits.last().second)

        val again = vm(editState())
        advanceUntilIdle()
        again.updateCaption("   ")
        again.updatePlace("")
        again.post()
        advanceUntilIdle()
        assertEquals(UpdateMomentRequest(null, null), repository.edits.last().second)
    }

    @Test fun anotherMembersMomentCannotBeEdited() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1", authorId = "user-other"))
        val vm = vm(editState())
        advanceUntilIdle()
        assertEquals(PostStatus.Unavailable("Only the author can edit this moment.", canRetry = false), vm.state.value.status)
        assertFalse(vm.state.value.canPost)
        vm.post()
        advanceUntilIdle()
        assertTrue(repository.edits.isEmpty())
    }

    @Test fun serverRefusalIsShownAndSaveCanBeRetried() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1", authorId = ME))
        repository.editMomentResult = ApiResult.Failure(ApiError.Unexpected(403, "FORBIDDEN"))
        val vm = vm(editState())
        advanceUntilIdle()
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Failed("Only the author can edit this moment."), vm.state.value.status)

        repository.editMomentResult = null
        vm.post()
        advanceUntilIdle()
        assertEquals(PostStatus.Posted, vm.state.value.status)
        assertEquals(2, repository.edits.size)
    }

    @Test fun aMomentThatCouldNotLoadOffersTryAgain() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Failure(ApiError.Network)
        val vm = vm(editState())
        advanceUntilIdle()
        assertEquals(true, (vm.state.value.status as PostStatus.Unavailable).canRetry)
        repository.momentResult = ApiResult.Success(moment("m1", authorId = ME))
        vm.retryLoad()
        advanceUntilIdle()
        assertEquals(PostStatus.Editing, vm.state.value.status)
        assertEquals("caption m1", vm.state.value.caption)
    }
}
