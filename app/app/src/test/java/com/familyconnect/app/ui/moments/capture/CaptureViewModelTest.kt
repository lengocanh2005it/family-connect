package com.familyconnect.app.ui.moments.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.moments.CreateMomentRequest
import com.familyconnect.app.api.moments.CreatedMoment
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.moments.UploadedMedia
import com.familyconnect.app.core.drafts.FakeDraftStore
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MomentOutbox
import com.familyconnect.app.core.outbox.QueuedMoment
import com.familyconnect.app.core.outbox.OutboxMoment
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.flow.flowOf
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        override fun exists(uri: String) = uri !in deleted
    }

    private class FakeOutbox : MomentOutbox {
        val queued = mutableListOf<Pair<String, QueuedMoment>>()
        var gate: CompletableDeferred<Unit>? = null
        var accepts = true
        override fun moments(familyId: String) = flowOf(emptyList<OutboxMoment>())
        override suspend fun retry(familyId: String, requestId: String): Boolean = error("unused")
        override suspend fun discard(familyId: String, requestId: String): Boolean = error("unused")
        override suspend fun enqueue(familyId: String, moment: QueuedMoment): Boolean {
            gate?.await()
            if (accepts) queued += familyId to moment
            return accepts
        }
    }

    private class FakeLocation(var result: suspend (Boolean) -> LocationFix) : LocationFixSource {
        val calls = mutableListOf<Boolean>()
        override suspend fun current(precise: Boolean): LocationFix { calls += precise; return result(precise) }
    }

    private class FakeEncoder : UploadPhotoEncoder {
        val encoded = mutableListOf<String>()
        val rotations = mutableListOf<Int>()
        val crops = mutableListOf<PhotoCrop?>()
        override suspend fun encode(uri: String, rotation: Int, crop: PhotoCrop?): ByteArray {
            encoded += uri
            rotations += rotation
            crops += crop
            return byteArrayOf(1, 2, 3)
        }
    }

    private class FakeUploads : MomentUploadRepository {
        val uploads = mutableListOf<String>()
        val creates = mutableListOf<Pair<String, CreateMomentRequest>>()
        var uploadGate: CompletableDeferred<Unit>? = null
        var createResults = ArrayDeque<ApiResult<CreatedMoment>>()
        var uploadFailures = ArrayDeque<ApiResult.Failure>()
        val progress = mutableListOf<Float>()

        override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray, session: AccessToken?, onProgress: (Float) -> Unit): ApiResult<UploadedMedia> {
            uploads += familyId
            uploadFailures.removeFirstOrNull()?.let { return it }
            onProgress(.5f)
            uploadGate?.await()
            onProgress(1f)
            return ApiResult.Success(UploadedMedia("media-${uploads.size}"))
        }

        var beforeCreate: () -> Unit = {}

        override suspend fun createMoment(familyId: String, request: CreateMomentRequest, session: AccessToken?): ApiResult<CreatedMoment> {
            beforeCreate()
            creates += familyId to request
            return createResults.removeFirstOrNull() ?: ApiResult.Success(CreatedMoment("moment-1"))
        }
    }

    private class FakeFamilies(var families: List<MyFamily>) : FamilyRepository {
        override suspend fun create(name: String, requestId: String) = error("unused")
        override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> = ApiResult.Success(families)
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }

    private val store = FakePhotoStore()
    private val location = FakeLocation { fix }
    private val encoder = FakeEncoder()
    private val uploads = FakeUploads()
    private val families = FakeFamilies(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER)))
    private val outbox = FakeOutbox()
    private val drafts = FakeDraftStore()

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) =
        CaptureViewModel(saved, store, location, clock, encoder, uploads, families, outbox, drafts)

    private fun CaptureViewModel.withPhoto() = apply {
        preparePhoto()
        onPhotoResult(saved = true)
    }

    @Test
    fun postUploadsThenCreatesMomentWithoutPlaceByDefault() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        vm.updateCaption("  Sunset  ")
        vm.post(detectedPlaceName = "Da Lat")
        advanceUntilIdle()

        assertEquals(PostState.Posted, vm.state.value.post)
        assertEquals(listOf("family-1"), uploads.uploads)
        val (familyId, request) = uploads.creates.single()
        assertEquals("family-1", familyId)
        assertEquals("Sunset", request.caption)
        assertEquals(listOf("media-1"), request.mediaIds)
        assertNull(request.placeName)
        assertNull(request.lat)
        assertNull(request.lon)
        assertEquals("2026-12-02T08:00:00Z", request.momentAt)
    }

    @Test
    fun postSendsPlaceOnlyWhenAttached() = runTest(dispatcher) {
        val vm = viewModel()
        vm.enableLocation(precise = true)
        vm.withPhoto()
        advanceUntilIdle()
        vm.post(detectedPlaceName = "Ben Thanh")
        advanceUntilIdle()

        val request = uploads.creates.single().second
        assertEquals("Ben Thanh", request.placeName)
        assertEquals(fix.latitude, request.lat)
        assertEquals(fix.longitude, request.lon)
    }

    @Test
    fun doubleTapPostCreatesOneMoment() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        uploads.uploadGate = gate
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        assertEquals(PostState.Uploading(.5f), vm.state.value.post)
        vm.post(null)
        gate.complete(Unit)
        advanceUntilIdle()
        vm.post(null)
        advanceUntilIdle()

        assertEquals(1, uploads.uploads.size)
        assertEquals(1, uploads.creates.size)
        assertEquals(PostState.Posted, vm.state.value.post)
    }

    @Test
    fun retryAfterCreateFailureReusesRequestIdAndUploadedMedia() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(503, null)))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        assertTrue(vm.state.value.post is PostState.Failed)

        vm.post(null)
        advanceUntilIdle()

        assertEquals(PostState.Posted, vm.state.value.post)
        assertEquals(1, uploads.uploads.size)
        assertEquals(1, encoder.encoded.size)
        val (first, second) = uploads.creates.map { it.second.requestId }
        assertEquals(first, second)
    }

    @Test
    fun offlineUploadHandsThePostToTheOutboxWithItsPhotos() = runTest(dispatcher) {
        uploads.uploadFailures.addLast(ApiResult.Failure(ApiError.Network))
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto()
        vm.rotatePhoto()
        vm.updateCaption("Offline")
        vm.post(null)
        advanceUntilIdle()

        assertEquals(PostState.Queued, vm.state.value.post)
        assertFalse(vm.state.value.canEdit)
        val (familyId, moment) = outbox.queued.single()
        assertEquals("family-1", familyId)
        assertEquals("Offline", moment.request.caption)
        assertEquals(listOf("content://test/photo1.jpg"), moment.photos.map { it.uri })
        assertEquals(90, moment.photos.single().rotation)
        assertNull(moment.photos.single().mediaId)
        assertTrue(uploads.creates.isEmpty())
        assertTrue(store.deleted.isEmpty())
        assertEquals(PostState.Queued, viewModel(saved).state.value.post)
    }

    @Test
    fun leavingWhileOutboxAcceptsThePostDoesNotDeleteItsPhotos() = runTest(dispatcher) {
        uploads.uploadFailures.addLast(ApiResult.Failure(ApiError.Network))
        val gate = CompletableDeferred<Unit>().also { outbox.gate = it }
        val vm = viewModel().withPhoto()
        val owner = ViewModelStore().apply { put("capture", vm) }
        vm.post(null)
        runCurrent()
        vm.discardDraft()
        owner.clear()
        runCurrent()
        assertTrue(store.deleted.isEmpty())
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, outbox.queued.size)
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun leavingDuringARejectedHandoffStillCleansUpItsPhotos() = runTest(dispatcher) {
        uploads.uploadFailures.addLast(ApiResult.Failure(ApiError.Network))
        outbox.accepts = false
        val gate = CompletableDeferred<Unit>().also { outbox.gate = it }
        val vm = viewModel().withPhoto()
        val owner = ViewModelStore().apply { put("capture", vm) }
        vm.post(null)
        runCurrent()
        vm.discardDraft()
        owner.clear()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(outbox.queued.isEmpty())
        assertEquals(listOf("content://test/photo1.jpg"), store.deleted)
    }

    @Test
    fun offlineCreationQueuesTheSameRequestIdWithTheUploadedMedia() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Network))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()

        assertEquals(PostState.Queued, vm.state.value.post)
        val moment = outbox.queued.single().second
        assertEquals(uploads.creates.single().second.requestId, moment.request.requestId)
        assertEquals(listOf("media-1"), moment.photos.map { it.mediaId })
        assertFalse(vm.state.value.hasUnconfirmedPost)
        vm.post(null)
        advanceUntilIdle()
        assertEquals(1, outbox.queued.size)
    }

    @Test
    fun newPhotoAfterRejectedCreationGetsNewRequestId() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Validation("Rejected")))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        vm.withPhoto()
        assertEquals(PostState.Idle, vm.state.value.post)
        vm.post(null)
        advanceUntilIdle()

        assertEquals(2, uploads.uploads.size)
        val (first, second) = uploads.creates.map { it.second.requestId }
        assertTrue(first != second)
    }

    @Test
    fun validationErrorUsesTheAppMessageInsteadOfServerText() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Validation("private server detail")))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()

        assertEquals(PostState.Failed(UiText(R.string.moments_post_rejected)), vm.state.value.post)
    }

    @Test
    fun postWithoutFamilyFailsWithoutUploading() = runTest(dispatcher) {
        families.families = emptyList()
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()

        assertTrue(vm.state.value.post is PostState.Failed)
        assertTrue(uploads.uploads.isEmpty())
    }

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
    fun anotherPhotoIsAddedAndShownLarge() = runTest(dispatcher) {
        val vm = viewModel()
        val first = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        val second = vm.preparePhoto()!!
        vm.onPhotoResult(saved = true)
        assertEquals(listOf(first, second), vm.state.value.photos.map { it.uri })
        assertEquals(second, vm.state.value.photo?.uri)
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun retakeReplacesTheSelectedPhotoInPlace() = runTest(dispatcher) {
        val vm = viewModel().withPhoto().withPhoto().withPhoto()
        val (first, second, third) = vm.state.value.photos.map { it.uri }
        vm.selectPhoto(1)
        val retaken = vm.preparePhoto(retake = true)!!
        vm.onPhotoResult(saved = true)

        assertEquals(listOf(first, retaken, third), vm.state.value.photos.map { it.uri })
        assertEquals(1, vm.state.value.selected)
        assertEquals(listOf(second), store.deleted)
    }

    @Test
    fun cancelledRetakeKeepsThePhoto() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        val photo = vm.state.value.photo!!.uri
        val pending = vm.preparePhoto(retake = true)!!
        vm.onPhotoResult(saved = false)

        assertEquals(listOf(photo), vm.state.value.photos.map { it.uri })
        assertEquals(listOf(pending), store.deleted)
    }

    @Test
    fun atMostTenPhotos() = runTest(dispatcher) {
        val vm = viewModel()
        repeat(MAX_PHOTOS) { vm.withPhoto() }
        assertFalse(vm.state.value.canAddPhoto)

        assertNull(vm.preparePhoto())
        assertNotNull(vm.state.value.message)
        assertEquals(MAX_PHOTOS, vm.state.value.photos.size)
        assertNotNull("retake still works when full", vm.preparePhoto(retake = true))
    }

    @Test
    fun selectingShowsThatPhotoLarge() = runTest(dispatcher) {
        val vm = viewModel().withPhoto().withPhoto()
        vm.selectPhoto(0)
        assertEquals(vm.state.value.photos[0], vm.state.value.photo)
        vm.selectPhoto(5)
        assertEquals("out of range is ignored", 0, vm.state.value.selected)
    }

    @Test
    fun deletingTheSelectedPhotoKeepsTheOthers() = runTest(dispatcher) {
        val vm = viewModel().withPhoto().withPhoto().withPhoto()
        val (first, second, third) = vm.state.value.photos.map { it.uri }
        vm.selectPhoto(2)
        vm.discardPhoto()

        assertEquals(listOf(first, second), vm.state.value.photos.map { it.uri })
        assertEquals("selection moves to the new last photo", 1, vm.state.value.selected)
        assertEquals(listOf(third), store.deleted)
    }

    @Test
    fun rotationTurnsAQuarterAtATimeAndIsUploaded() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        repeat(5) { vm.rotatePhoto() }
        assertEquals(90, vm.state.value.photo?.rotation)

        vm.post(null)
        advanceUntilIdle()
        assertEquals(listOf(90), encoder.rotations)
    }

    @Test
    fun postUploadsEveryPhotoInOrderAsOneMoment() = runTest(dispatcher) {
        val vm = viewModel().withPhoto().withPhoto().withPhoto()
        vm.selectPhoto(0)
        vm.post(null)
        advanceUntilIdle()

        assertEquals(PostState.Posted, vm.state.value.post)
        assertEquals(vm.state.value.photos.map { it.uri }, encoder.encoded)
        val request = uploads.creates.single().second
        assertEquals(listOf("media-1", "media-2", "media-3"), request.mediaIds)
    }

    @Test
    fun progressCoversAllPhotos() = runTest(dispatcher) {
        uploads.uploadGate = CompletableDeferred()
        val vm = viewModel().withPhoto().withPhoto()
        vm.post(null)
        runCurrent()
        assertEquals(PostState.Uploading(.25f), vm.state.value.post)
        uploads.uploadGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(PostState.Posted, vm.state.value.post)
    }

    @Test
    fun retryAfterAFailedUploadOnlySendsTheRest() = runTest(dispatcher) {
        uploads.uploadFailures.addLast(ApiResult.Failure(ApiError.Unexpected(500, null)))
        val vm = viewModel().withPhoto().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        assertTrue(vm.state.value.post is PostState.Failed)
        assertTrue(uploads.creates.isEmpty())

        vm.post(null)
        advanceUntilIdle()
        assertEquals(PostState.Posted, vm.state.value.post)
        assertEquals(listOf("media-2", "media-3"), uploads.creates.single().second.mediaIds)
    }

    @Test
    fun rotatingAnUploadedPhotoUploadsItAgain() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Validation("Rejected")))
        val vm = viewModel().withPhoto().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        vm.selectPhoto(0)
        vm.rotatePhoto()
        vm.post(null)
        advanceUntilIdle()

        assertEquals(3, uploads.uploads.size)
        assertEquals(listOf("media-3", "media-2"), uploads.creates.last().second.mediaIds)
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
    fun aKilledAppRestoresTheMomentDraftWithoutItsPlace() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        vm.enableLocation(precise = true)
        vm.updateCaption("Picnic")
        vm.rotatePhoto()
        advanceUntilIdle()
        assertTrue(vm.state.value.place is PlaceState.Attached)

        val restored = viewModel()
        advanceUntilIdle()

        val state = restored.state.value
        assertEquals(listOf("content://test/photo1.jpg"), state.photos.map { it.uri })
        assertEquals(90, state.photo!!.rotation)
        assertEquals("Picnic", state.caption)
        assertEquals(PlaceState.Off, state.place)
        assertNotNull(state.message)
        restored.post(null)
        advanceUntilIdle()
        val (_, request) = uploads.creates.single()
        assertNull(request.lat)
        assertNull(request.lon)
        assertNull(request.placeName)
    }

    @Test
    fun anOlderHandleDoesNotOverwriteNewerDraftEdits() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto()
        vm.updateCaption("Before background")
        advanceUntilIdle()
        val oldHandle = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        vm.updateCaption("Latest durable edit")
        vm.rotatePhoto()
        vm.withPhoto()
        advanceUntilIdle()
        val latestDraft = drafts.moment

        val restored = viewModel(oldHandle)
        advanceUntilIdle()

        assertEquals("Latest durable edit", restored.state.value.caption)
        assertEquals(vm.state.value.photos, restored.state.value.photos)
        assertEquals(vm.state.value.selected, restored.state.value.selected)
        assertEquals(latestDraft, drafts.moment)
    }

    @Test
    fun editsMadeWhileRestoringAnOlderHandleAreKept() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto()
        advanceUntilIdle()
        val oldHandle = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        vm.updateCaption("Stored edit")
        advanceUntilIdle()

        val restored = viewModel(oldHandle)
        restored.updateCaption("New interaction")
        advanceUntilIdle()

        assertEquals("New interaction", restored.state.value.caption)
        assertEquals("New interaction", drafts.moment!!.caption)
    }

    @Test
    fun aRestoredDraftDropsPhotosThatAreGone() = runTest(dispatcher) {
        viewModel().withPhoto().withPhoto().also { it.updateCaption("Two") }
        advanceUntilIdle()
        store.deleted += "content://test/photo1.jpg"

        val restored = viewModel()
        advanceUntilIdle()

        assertEquals(listOf("content://test/photo2.jpg"), restored.state.value.photos.map { it.uri })
        assertEquals("Two", restored.state.value.caption)
    }

    @Test
    fun anUnconfirmedPostIsRestoredWithItsPlaceAndTheSameRequest() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(500, null)))
        val vm = viewModel().withPhoto()
        vm.enableLocation(precise = true)
        advanceUntilIdle()
        vm.post("Park")
        advanceUntilIdle()
        val first = uploads.creates.single().second

        val restored = viewModel()
        advanceUntilIdle()

        assertTrue(restored.state.value.hasUnconfirmedPost)
        assertTrue(restored.state.value.place is PlaceState.Attached)
        restored.post(null)
        advanceUntilIdle()
        assertEquals(first, uploads.creates.last().second)
        assertEquals(PostState.Posted, restored.state.value.post)
        assertNull(drafts.moment)
    }

    @Test
    fun postingWaitsForRestorationAndPersistsTheExactSubmission() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto()
        advanceUntilIdle()
        val oldHandle = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        vm.updateCaption("Latest durable edit")
        val gate = CompletableDeferred<Unit>()
        drafts.momentReadGate = gate
        drafts.holdWrites = true
        var savedAtSend: String? = null
        uploads.beforeCreate = { savedAtSend = drafts.moment?.pendingRequest }

        val restored = viewModel(oldHandle)
        restored.post(null)
        restored.post(null)
        runCurrent()
        val sentWhileRestoring = uploads.creates.size
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(0, sentWhileRestoring)
        val request = uploads.creates.single().second
        assertEquals("Latest durable edit", request.caption)
        assertNotNull(savedAtSend)
        assertEquals(request, kotlinx.serialization.json.Json.decodeFromString(CreateMomentRequest.serializer(), savedAtSend!!))
    }

    @Test
    fun postingDuringRestorationDoesNotSendIfSavingFails() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        viewModel(saved).withPhoto()
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        drafts.momentReadGate = gate
        drafts.failMomentWrites = true
        val restored = viewModel(saved)

        restored.post(null)
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(uploads.creates.isEmpty())
        assertTrue(restored.state.value.post is PostState.Failed)
    }

    @Test
    fun anUnconfirmedPostIsSavedBeforeItIsSent() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        advanceUntilIdle()
        drafts.holdWrites = true
        var savedAtSend: String? = null
        uploads.beforeCreate = { savedAtSend = drafts.moment?.pendingRequest }
        vm.post(null)
        advanceUntilIdle()

        assertNotNull(savedAtSend)
    }

    @Test
    fun aPostIsNotSentUntilItsDraftIsSaved() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        advanceUntilIdle()
        drafts.failMomentWrites = true
        vm.post(null)
        advanceUntilIdle()
        assertTrue(uploads.creates.isEmpty())
        assertTrue(vm.state.value.post is PostState.Failed)

        drafts.failMomentWrites = false
        vm.post(null)
        advanceUntilIdle()
        assertEquals(1, uploads.creates.size)
        assertEquals(PostState.Posted, vm.state.value.post)
    }

    @Test
    fun aHandleSavedBeforeThePostTakesTheUnconfirmedPostFromTheDraft() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto()
        advanceUntilIdle()
        val beforePost = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(500, null)))
        vm.post(null)
        advanceUntilIdle()
        val first = uploads.creates.single().second

        val restored = viewModel(beforePost)
        advanceUntilIdle()
        assertTrue(restored.state.value.hasUnconfirmedPost)
        assertFalse(restored.state.value.canEdit)

        restored.post(null)
        advanceUntilIdle()
        assertEquals(listOf(first, first), uploads.creates.map { it.second })
        assertEquals(PostState.Posted, restored.state.value.post)
    }

    @Test
    fun aPurgeStopsAnOpenScreenFromSavingItsDraft() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        advanceUntilIdle()
        drafts.moment = null
        drafts.currentEpoch++
        vm.updateCaption("After logout")

        assertNull(drafts.moment)
        assertTrue(viewModel().also { advanceUntilIdle() }.state.value.photos.isEmpty())
    }

    @Test
    fun anUnconfirmedPostWhosePhotosAreGoneIsConfirmedWithTheSameRequest() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(500, null)))
        viewModel().withPhoto().also { advanceUntilIdle() }.post(null)
        advanceUntilIdle()
        val first = uploads.creates.single().second
        store.deleted += "content://test/photo1.jpg"

        val restored = viewModel()
        advanceUntilIdle()
        assertTrue(restored.state.value.photos.isEmpty())
        assertTrue(restored.state.value.hasUnconfirmedPost)

        uploads.createResults.addLast(ApiResult.Failure(ApiError.Network))
        restored.post(null)
        advanceUntilIdle()
        assertTrue(outbox.queued.isEmpty())
        assertTrue(restored.state.value.post is PostState.Failed)

        restored.post(null)
        advanceUntilIdle()
        assertEquals(listOf(first, first, first), uploads.creates.map { it.second })
        assertEquals(PostState.Posted, restored.state.value.post)
        assertNull(drafts.moment)
    }

    @Test
    fun leavingWithBackDiscardsTheDraftAndItsPhotos() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        advanceUntilIdle()
        assertNotNull(drafts.moment)
        val owner = ViewModelStore().apply { put("capture", vm) }

        vm.discardDraft()
        owner.clear()

        assertNull(drafts.moment)
        assertEquals(listOf("content://test/photo1.jpg"), store.deleted)
        assertTrue(viewModel().also { advanceUntilIdle() }.state.value.photos.isEmpty())
    }

    @Test
    fun clearingWithoutBackKeepsTheDraftPhotos() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        advanceUntilIdle()
        ViewModelStore().apply { put("capture", vm) }.clear()

        assertTrue(store.deleted.isEmpty())
        assertNotNull(drafts.moment)
    }

    @Test
    fun postingOrQueueingClearsTheDraft() = runTest(dispatcher) {
        viewModel().withPhoto().also { advanceUntilIdle() }.post(null)
        advanceUntilIdle()
        assertNull(drafts.moment)

        uploads.uploadFailures.addLast(ApiResult.Failure(ApiError.Network))
        viewModel().withPhoto().also { advanceUntilIdle() }.post(null)
        advanceUntilIdle()
        assertEquals(1, outbox.queued.size)
        assertNull(drafts.moment)
    }

    @Test
    fun anOpenScreenIsNotReplacedByTheDraft() = runTest(dispatcher) {
        viewModel().withPhoto()
        advanceUntilIdle()
        val saved = SavedStateHandle()
        val restored = viewModel(saved).withPhoto()
        advanceUntilIdle()
        assertEquals(1, restored.state.value.photos.size)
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

    @Test
    fun renamedPlaceIsPostedWithTheSameCoordinates() = runTest(dispatcher) {
        val vm = viewModel()
        vm.enableLocation(precise = true)
        vm.withPhoto()
        advanceUntilIdle()
        vm.renamePlace("  Nhà bà ngoại  ")
        assertEquals("Nhà bà ngoại", vm.state.value.customPlaceName)
        vm.post(detectedPlaceName = "Ben Thanh")
        advanceUntilIdle()

        val request = uploads.creates.single().second
        assertEquals("Nhà bà ngoại", request.placeName)
        assertEquals(fix.latitude, request.lat)
        assertEquals(fix.longitude, request.lon)
    }

    @Test
    fun blankRenameGoesBackToTheDetectedName() = runTest(dispatcher) {
        val vm = viewModel()
        vm.enableLocation(precise = true)
        vm.withPhoto()
        advanceUntilIdle()
        vm.renamePlace("Home")
        vm.renamePlace("   ")
        assertNull(vm.state.value.customPlaceName)
        vm.post(detectedPlaceName = "Ben Thanh")
        advanceUntilIdle()

        assertEquals("Ben Thanh", uploads.creates.single().second.placeName)
    }

    @Test
    fun renameIsCappedAndIgnoredWithoutAttachedPlace() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        vm.renamePlace("Home")
        assertNull("no place attached", vm.state.value.customPlaceName)

        vm.enableLocation(precise = true)
        advanceUntilIdle()
        vm.renamePlace("x".repeat(300))
        assertEquals(PLACE_NAME_MAX_LENGTH, vm.state.value.customPlaceName?.length)
    }

    @Test
    fun turningLocationOffClearsTheCustomName() = runTest(dispatcher) {
        val vm = viewModel()
        vm.enableLocation(precise = true)
        vm.withPhoto()
        advanceUntilIdle()
        vm.renamePlace("Home")
        vm.withPhoto()
        advanceUntilIdle()
        assertEquals("another photo keeps the place", "Home", vm.state.value.customPlaceName)
        assertEquals(1, location.calls.size)

        vm.renamePlace("Home")
        vm.disableLocation()
        assertNull(vm.state.value.customPlaceName)
    }

    @Test
    fun customPlaceNameSurvivesProcessRecreation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.enableLocation(precise = true)
        vm.withPhoto()
        advanceUntilIdle()
        vm.renamePlace("Home")

        assertEquals("Home", viewModel(saved).state.value.customPlaceName)
    }

    @Test
    fun photosSelectionAndRotationSurviveProcessRecreation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto().withPhoto()
        vm.selectPhoto(0)
        vm.rotatePhoto()

        val restored = viewModel(saved).state.value
        assertEquals(vm.state.value.photos, restored.photos)
        assertEquals(0, restored.selected)
        assertEquals(90, restored.photo?.rotation)
    }

    @Test
    fun cropIsKeptOnThePhotoAndUploaded() = runTest(dispatcher) {
        val vm = viewModel().withPhoto().withPhoto()
        vm.selectPhoto(0)
        val crop = PhotoCrop(.1f, .2f, .5f, .6f)
        vm.cropPhoto(crop)

        assertEquals(crop, vm.state.value.photos[0].crop)
        assertNull("only the selected photo", vm.state.value.photos[1].crop)
        vm.post(null)
        advanceUntilIdle()
        assertEquals(listOf(crop, null), encoder.crops)
    }

    @Test
    fun cropIsClampedInsideThePhotoAndWholeMeansNone() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        vm.cropPhoto(PhotoCrop(.8f, -.2f, .5f, 1.4f))
        assertEquals(PhotoCrop(.5f, 0f, .5f, 1f), vm.state.value.photo?.crop)

        vm.cropPhoto(PhotoCrop(0f, 0f, 1f, 1f))
        assertNull(vm.state.value.photo?.crop)
    }

    @Test
    fun rotatingDropsTheCrop() = runTest(dispatcher) {
        val vm = viewModel().withPhoto()
        vm.cropPhoto(PhotoCrop(.1f, .1f, .5f, .5f))
        vm.rotatePhoto()
        assertNull(vm.state.value.photo?.crop)
        assertEquals(90, vm.state.value.photo?.rotation)
    }

    @Test
    fun croppingAnUploadedPhotoUploadsItAgain() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Validation("Rejected")))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        vm.cropPhoto(PhotoCrop(.1f, .1f, .5f, .5f))
        vm.post(null)
        advanceUntilIdle()

        assertEquals(2, uploads.uploads.size)
        assertEquals(listOf("media-2"), uploads.creates.last().second.mediaIds)
    }

    @Test
    fun cropSurvivesProcessRecreation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved).withPhoto().withPhoto()
        vm.cropPhoto(PhotoCrop(.1f, .2f, .5f, .6f))

        val restored = viewModel(saved).state.value
        assertNull(restored.photos[0].crop)
        assertEquals(PhotoCrop(.1f, .2f, .5f, .6f), restored.photos[1].crop)
    }
    @Test
    fun uncertainCreationLocksEditsAndRetriesTheExactRequest() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(503, null)))
        val vm = viewModel().withPhoto()
        vm.updateCaption("Original")
        vm.post(null)
        advanceUntilIdle()
        val originalPhotos = vm.state.value.photos
        assertTrue(vm.state.value.hasUnconfirmedPost)
        assertFalse(vm.state.value.canAddPhoto)

        assertNull(vm.preparePhoto())
        assertNull(vm.preparePhoto(retake = true))
        vm.rotatePhoto()
        vm.cropPhoto(PhotoCrop(.1f, .1f, .5f, .5f))
        vm.discardPhoto()
        vm.updateCaption("Changed")
        vm.enableLocation(true)
        assertEquals(originalPhotos, vm.state.value.photos)
        assertEquals("Original", vm.state.value.caption)
        assertEquals(PlaceState.Off, vm.state.value.place)

        vm.post("Different place")
        advanceUntilIdle()
        assertEquals(uploads.creates.first(), uploads.creates.last())
        assertEquals(1, uploads.uploads.size)
        assertEquals(PostState.Posted, vm.state.value.post)
    }

    @Test
    fun uncertainCreationSurvivesProcessDeathWithTheOriginalPayload() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(500, null)))
        val saved = SavedStateHandle()
        viewModel(saved).withPhoto().apply {
            updateCaption("Original")
            post(null)
        }
        advanceUntilIdle()
        val original = uploads.creates.single()
        val restored = viewModel(saved)
        assertTrue(restored.state.value.hasUnconfirmedPost)
        restored.post(null)
        advanceUntilIdle()
        assertEquals(original, uploads.creates.last())
        assertEquals(1, uploads.uploads.size)
        assertEquals(PostState.Posted, restored.state.value.post)
    }

    @Test
    fun conflictDoesNotDiscardTheUnresolvedSubmission() = runTest(dispatcher) {
        uploads.createResults.addLast(ApiResult.Failure(ApiError.Unexpected(409, null)))
        val vm = viewModel().withPhoto()
        vm.post(null)
        advanceUntilIdle()
        vm.post(null)
        advanceUntilIdle()
        assertEquals(uploads.creates.first(), uploads.creates.last())
        assertEquals(1, uploads.uploads.size)
    }

}
