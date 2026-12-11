package com.familyconnect.app.ui.moments.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.moments.CreateMomentRequest
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.core.drafts.DraftPhoto
import com.familyconnect.app.core.drafts.DraftStore
import com.familyconnect.app.core.drafts.MomentDraft
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MomentOutbox
import com.familyconnect.app.core.outbox.QueuedMoment
import com.familyconnect.app.core.outbox.QueuedPhoto
import com.familyconnect.app.ui.home.share.DeviceZoneClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@HiltViewModel
internal class CaptureViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val photoStore: CapturePhotoStore,
    private val locationSource: LocationFixSource,
    @DeviceZoneClock private val clock: Clock,
    private val encoder: UploadPhotoEncoder,
    private val uploads: MomentUploadRepository,
    private val families: FamilyRepository,
    private val outbox: MomentOutbox,
    private val drafts: DraftStore,
) : ViewModel() {
    private val _state = MutableStateFlow(restore())
    val state = _state.asStateFlow()
    private var locationJob: Job? = null
    private var postJob: Job? = null
    private var isHandingOff = false
    private var isCleared = false

    private val draftEpoch = drafts.epoch()
    private var draftReady = savedState.get<String>(PENDING_REQUEST) != null
    private var draftChangedWhileLoading = false
    private var discarded = false
    private val draftRestoreJob: Job?

    init {
        draftRestoreJob = if (!draftReady) viewModelScope.launch { restoreDraft() } else null
    }

    fun preparePhoto(retake: Boolean = false): String? {
        val current = _state.value
        if (!canEdit()) return null
        savedState[RETAKE_URI] = if (retake) current.photo?.uri else null
        if (savedState.get<String>(RETAKE_URI) == null && current.photos.size >= MAX_PHOTOS) {
            update { it.copy(message = "A moment can have up to $MAX_PHOTOS photos.") }
            return null
        }
        return try {
            photoStore.newPhoto().also { savedState[PENDING_URI] = it }
        } catch (_: Exception) {
            update { it.copy(message = "Unable to prepare storage for the photo.") }
            null
        }
    }

    fun onPhotoResult(saved: Boolean) {
        val pending = savedState.get<String>(PENDING_URI) ?: return
        savedState[PENDING_URI] = null
        val retakeIndex = savedState.get<String>(RETAKE_URI)
            ?.let { uri -> _state.value.photos.indexOfFirst { it.uri == uri } }
            ?.takeIf { it >= 0 }
        savedState[RETAKE_URI] = null
        if (!saved || !_state.value.canEdit || (retakeIndex == null && _state.value.photos.size >= MAX_PHOTOS)) {
            photoStore.delete(pending)
            return
        }
        savedState[REQUEST_ID] = null
        val taken = CapturedPhoto(pending, clock.millis())
        if (retakeIndex != null) {
            val old = _state.value.photos[retakeIndex]
            photoStore.delete(old.uri)
            forgetMedia(old.uri)
        }
        val shouldLocate = _state.value.place == PlaceState.Waiting || _state.value.place is PlaceState.Failed
        update {
            val photos = if (retakeIndex != null) {
                it.photos.toMutableList().apply { set(retakeIndex, taken) }
            } else {
                it.photos + taken
            }
            it.copy(photos = photos, selected = retakeIndex ?: photos.lastIndex, message = null, post = PostState.Idle,
                place = if (shouldLocate) PlaceState.Locating else it.place)
        }
        if (shouldLocate) locate()
    }

    fun rotatePhoto() = editSelected { it.copy(rotation = (it.rotation + 90) % 360, crop = null) }

    fun cropPhoto(crop: PhotoCrop?) {
        val kept = crop?.clamped()?.takeUnless { it.isWhole }
        if (_state.value.photo?.crop == kept) return
        editSelected { it.copy(crop = kept) }
    }

    private inline fun editSelected(change: (CapturedPhoto) -> CapturedPhoto) {
        val current = _state.value
        val photo = current.photo ?: return
        if (!canEdit()) return
        forgetMedia(photo.uri)
        savedState[REQUEST_ID] = null
        val edited = change(photo)
        update { it.copy(photos = it.photos.toMutableList().apply { set(it.selected, edited) }, post = PostState.Idle) }
    }

    fun selectPhoto(index: Int) {
        if (index in _state.value.photos.indices) update { it.copy(selected = index) }
    }

    fun onCameraUnavailable() {
        savedState.get<String>(PENDING_URI)?.let(photoStore::delete)
        savedState[PENDING_URI] = null
        savedState[RETAKE_URI] = null
        update { it.copy(message = "No camera app is available on this device.") }
    }

    fun enableLocation(precise: Boolean) {
        if (!canEdit()) return
        savedState[PRECISE] = precise
        if (_state.value.photo == null) update { it.copy(place = PlaceState.Waiting, message = null) }
        else locate()
    }

    fun disableLocation() {
        if (!canEdit()) return
        locationJob?.cancel()
        update { it.copy(place = PlaceState.Off, customPlaceName = null) }
    }

    fun renamePlace(name: String) {
        if (_state.value.place !is PlaceState.Attached || !canEdit()) return
        update { it.copy(customPlaceName = name.trim().ifEmpty { null }?.take(PLACE_NAME_MAX_LENGTH)) }
    }

    fun onLocationDenied() {
        disableLocation()
        update { it.copy(message = "Location permission was denied. The photo is kept without a place.") }
    }

    fun retryLocation() {
        if (_state.value.place is PlaceState.Failed && _state.value.photo != null) locate()
    }

    fun discardPhoto() {
        val current = _state.value
        if (!canEdit()) return
        val removed = current.photo ?: return
        photoStore.delete(removed.uri)
        forgetMedia(removed.uri)
        savedState[REQUEST_ID] = null
        val photos = current.photos - removed
        if (photos.isEmpty()) locationJob?.cancel()
        update {
            it.copy(
                photos = photos,
                selected = it.selected.coerceAtMost(photos.lastIndex).coerceAtLeast(0),
                place = when {
                    photos.isNotEmpty() || it.place == PlaceState.Off -> it.place
                    else -> PlaceState.Waiting
                },
                customPlaceName = it.customPlaceName.takeIf { photos.isNotEmpty() },
                post = PostState.Idle,
            )
        }
    }

    fun updateCaption(value: String) {
        if (canEdit()) update { it.copy(caption = value.take(CAPTION_MAX_LENGTH)) }
    }

    private fun canEdit(): Boolean {
        if (_state.value.hasUnconfirmedPost) {
            update { it.copy(message = "This moment may already be posted. Tap Post to confirm it before editing.") }
        }
        return _state.value.canEdit
    }

    fun dismissMessage() = update { it.copy(message = null) }

    fun post(detectedPlaceName: String?) {
        if (postJob?.isActive == true) return
        postJob = viewModelScope.launch {
            draftRestoreJob?.join()
            val current = _state.value
            val pending = savedState.get<String>(PENDING_REQUEST)?.let {
                Json.decodeFromString(CreateMomentRequest.serializer(), it)
            }
            val photos = current.photos.takeIf { it.isNotEmpty() || pending != null } ?: return@launch
            if (current.isPosting || current.post == PostState.Posted || current.post == PostState.Queued) return@launch
            val requestId = savedState.get<String>(REQUEST_ID) ?: UUID.randomUUID().toString().also { savedState[REQUEST_ID] = it }
            val attached = current.place as? PlaceState.Attached
            val request = pending ?: CreateMomentRequest(
                requestId = requestId,
                caption = current.caption.trim().ifEmpty { null },
                placeName = (current.customPlaceName ?: detectedPlaceName)?.trim()?.ifEmpty { null }?.take(PLACE_NAME_MAX_LENGTH)?.takeIf { attached != null },
                lat = attached?.fix?.latitude,
                lon = attached?.fix?.longitude,
                momentAt = Instant.ofEpochMilli(photos.first().takenAtMillis).toString(),
            )
            update { it.copy(post = PostState.Uploading(0f), message = null) }
            val outcome = if (pending != null) {
                createMoment(checkNotNull(savedState[FAMILY_ID]), photos, pending)
            } else submit(photos, request)
            update { it.copy(post = outcome) }
        }
    }

    fun discardDraft() {
        discarded = true
        drafts.clearMomentDraft(draftEpoch)
    }

    override fun onCleared() {
        isCleared = true
        savedState.get<String>(PENDING_URI)?.let(photoStore::delete)
        if (!isHandingOff && !keepsDraft()) deleteUnqueuedPhotos()
    }

    private fun keepsDraft() = !discarded && _state.value.post != PostState.Posted

    private fun deleteUnqueuedPhotos() {
        if (savedState.get<Boolean>(HANDED_OFF) == true) return
        _state.value.photos.forEach { photoStore.delete(it.uri) }
    }

    private suspend fun submit(photos: List<CapturedPhoto>, request: CreateMomentRequest): PostState {
        val familyId = savedState.get<String>(FAMILY_ID) ?: when (val result = families.list()) {
            is ApiResult.Failure -> return PostState.Failed(failureMessage(result.error))
            is ApiResult.Success -> result.value.singleOrNull()?.id?.also { savedState[FAMILY_ID] = it }
                ?: return PostState.Failed("Join or create a family before posting a moment.")
        }
        val mediaIds = photos.mapIndexed { index, photo ->
            uploadedMedia()[photo.uri] ?: run {
                val jpeg = try {
                    encoder.encode(photo.uri, photo.rotation, photo.crop)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    return PostState.Failed(
                        if (photos.size == 1) "Unable to read this photo. Retake it and try again."
                        else "Unable to read photo ${index + 1}. Remove it and try again.",
                    )
                }
                val uploaded = uploads.uploadPhoto(familyId, jpeg) { progress ->
                    val overall = (index + progress) / photos.size
                    _state.update { if (it.post is PostState.Uploading) it.copy(post = PostState.Uploading(overall)) else it }
                }
                when (uploaded) {
                    is ApiResult.Failure -> return if (uploaded.error == ApiError.Network) {
                        queue(familyId, photos, request)
                    } else {
                        PostState.Failed(failureMessage(uploaded.error))
                    }
                    is ApiResult.Success -> uploaded.value.id.also { rememberMedia(photo.uri, it) }
                }
            }
        }
        return createMoment(familyId, photos, request.copy(mediaIds = mediaIds))
    }

    private suspend fun createMoment(familyId: String, photos: List<CapturedPhoto>, request: CreateMomentRequest): PostState {
        // Persist the exact submission before sending: a lost response must retry the same payload.
        savedState[PENDING_REQUEST] = Json.encodeToString(CreateMomentRequest.serializer(), request)
        update { it.copy(post = PostState.Creating, hasUnconfirmedPost = true) }
        if (!drafts.flush()) return PostState.Failed("Unable to save this post on your phone. Free up some storage, then tap Post to try again.")
        return when (val created = uploads.createMoment(familyId, request)) {
            is ApiResult.Success -> {
                savedState[PENDING_REQUEST] = null
                update { it.copy(hasUnconfirmedPost = false) }
                PostState.Posted
            }
            is ApiResult.Failure -> {
                val error = created.error
                if (error == ApiError.Network) {
                    val queueable = request.mediaIds == null || request.mediaIds.size == photos.size
                    return if (queueable) queue(familyId, photos, request) else PostState.Failed(failureMessage(error))
                }
                val status = (error as? ApiError.Unexpected)?.status
                if (error is ApiError.Validation || error == ApiError.Unauthorized || status in listOf(400, 403, 404, 413, 422)) {
                    savedState[PENDING_REQUEST] = null
                    update { it.copy(hasUnconfirmedPost = false) }
                }
                PostState.Failed(failureMessage(error))
            }
        }
    }

    private suspend fun queue(familyId: String, photos: List<CapturedPhoto>, request: CreateMomentRequest): PostState {
        val media = uploadedMedia()
        val ids = request.mediaIds?.takeIf { it.size == photos.size }
        val moment = QueuedMoment(
            request.copy(mediaIds = null),
            photos.mapIndexed { index, photo ->
                QueuedPhoto(
                    photo.uri, photo.rotation,
                    photo.crop?.let { listOf(it.left, it.top, it.width, it.height) },
                    ids?.get(index) ?: media[photo.uri],
                )
            },
        )
        isHandingOff = true
        return try {
            withContext(NonCancellable) {
                if (!outbox.enqueue(familyId, moment)) return@withContext PostState.Failed(failureMessage(ApiError.Unauthorized))
                savedState[HANDED_OFF] = true
                savedState[PENDING_REQUEST] = null
                update { it.copy(hasUnconfirmedPost = false) }
                PostState.Queued
            }
        } finally {
            isHandingOff = false
            if (isCleared && !keepsDraft()) deleteUnqueuedPhotos()
        }
    }

    private fun failureMessage(error: ApiError): String {
        val status = (error as? ApiError.Unexpected)?.status
        if (status == 404) forgetUpload()
        if (status == 404) savedState[FAMILY_ID] = null
        return when {
            error == ApiError.Network -> "No connection. Your photos are kept, tap Post to try again."
            error == ApiError.Unauthorized -> "Your session has expired. Sign in again to post."
            status == 413 -> "This photo is too large to upload."
            status == 404 -> "This family is no longer available. Tap Post to try again."
            status == 409 -> "This post could not be confirmed. Tap Post to retry the original submission."
            error is ApiError.Validation -> error.message ?: "The moment was rejected. Check the photo and caption."
            else -> "Unable to post right now. Tap Post to try again."
        }
    }

    private fun forgetUpload() {
        savedState[REQUEST_ID] = null
        savedState[UPLOADED_URIS] = null
        savedState[UPLOADED_IDS] = null
    }

    private fun uploadedMedia(): Map<String, String> {
        val uris = savedState.get<ArrayList<String>>(UPLOADED_URIS).orEmpty()
        val ids = savedState.get<ArrayList<String>>(UPLOADED_IDS).orEmpty()
        return uris.zip(ids).toMap()
    }

    private fun rememberMedia(uri: String, mediaId: String) = saveMedia(uploadedMedia() + (uri to mediaId))

    private fun forgetMedia(uri: String) = saveMedia(uploadedMedia() - uri)

    private fun saveMedia(media: Map<String, String>) {
        savedState[UPLOADED_URIS] = ArrayList(media.keys)
        savedState[UPLOADED_IDS] = ArrayList(media.values)
    }

    private fun locate() {
        locationJob?.cancel()
        val precise = savedState.get<Boolean>(PRECISE) ?: false
        update { it.copy(place = PlaceState.Locating, customPlaceName = null) }
        locationJob = viewModelScope.launch {
            val next = try {
                PlaceState.Attached(withTimeout(LOCATION_TIMEOUT_MS) { locationSource.current(precise) }, precise)
            } catch (_: TimeoutCancellationException) {
                PlaceState.Failed("Location timed out. Try again near a window or outdoors.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                PlaceState.Failed("Unable to get your location. Check that location is turned on.")
            }
            update { it.copy(place = next) }
        }
    }

    private inline fun update(transform: (CaptureUiState) -> CaptureUiState) {
        if (!draftReady) draftChangedWhileLoading = true
        persist(_state.updateAndGet(transform))
    }

    private fun persist(state: CaptureUiState) {
        savedState[PHOTO_URIS] = ArrayList(state.photos.map { it.uri })
        savedState[PHOTO_TAKEN_AT] = state.photos.map { it.takenAtMillis }.toLongArray()
        savedState[PHOTO_ROTATIONS] = state.photos.map { it.rotation }.toIntArray()
        savedState[PHOTO_CROPS] = state.photos.flatMap { photo ->
            photo.crop?.let { listOf(it.left, it.top, it.width, it.height) } ?: List(4) { Float.NaN }
        }.toFloatArray()
        savedState[SELECTED] = state.selected
        savedState[CAPTION] = state.caption
        savedState[PLACE_ON] = state.place != PlaceState.Off
        val attached = state.place as? PlaceState.Attached
        savedState[FIX_LAT] = attached?.fix?.latitude
        savedState[FIX_LON] = attached?.fix?.longitude
        savedState[FIX_ACCURACY] = attached?.fix?.accuracyMeters
        savedState[CUSTOM_PLACE_NAME] = state.customPlaceName.takeIf { attached != null }
        saveDraft(state)
    }

    private fun saveDraft(state: CaptureUiState) {
        if (!draftReady || discarded) return
        val finished = state.post == PostState.Posted || state.post == PostState.Queued || savedState.get<Boolean>(HANDED_OFF) == true
        val empty = state.photos.isEmpty() && state.caption.isBlank() && savedState.get<String>(PENDING_REQUEST) == null
        if (finished || empty) return drafts.clearMomentDraft(draftEpoch)
        drafts.saveMomentDraft(
            draftEpoch,
            MomentDraft(
                photos = state.photos.map { photo ->
                    DraftPhoto(photo.uri, photo.takenAtMillis, photo.rotation, photo.crop?.let { listOf(it.left, it.top, it.width, it.height) })
                },
                selected = state.selected,
                caption = state.caption,
                placeWasOn = state.place != PlaceState.Off,
                familyId = savedState.get<String>(FAMILY_ID),
                requestId = savedState.get<String>(REQUEST_ID),
                pendingRequest = savedState.get<String>(PENDING_REQUEST),
                uploadedMedia = uploadedMedia(),
            ),
        )
    }

    private suspend fun restoreDraft() {
        val draft = drafts.momentDraft(draftEpoch)
        draftReady = true
        val current = _state.value
        val untouched = !draftChangedWhileLoading && current.post == PostState.Idle && savedState.get<Boolean>(HANDED_OFF) != true
        val unconfirmedOnlyInDraft = draft?.pendingRequest != null && !current.hasUnconfirmedPost &&
            current.post == PostState.Idle && savedState.get<Boolean>(HANDED_OFF) != true
        if (draft == null || !(untouched || unconfirmedOnlyInDraft) || discarded) return saveDraft(current)
        val photos = draft.photos.filter { photoStore.exists(it.uri) }.map { photo ->
            CapturedPhoto(photo.uri, photo.takenAtMillis, photo.rotation, photo.crop?.takeIf { it.size == 4 }?.let { PhotoCrop(it[0], it[1], it[2], it[3]) })
        }
        val pending = draft.pendingRequest?.let {
            runCatching { Json.decodeFromString(CreateMomentRequest.serializer(), it) }.getOrNull()
        }
        if (photos.isEmpty() && draft.caption.isBlank() && pending == null) return drafts.clearMomentDraft(draftEpoch)
        savedState[FAMILY_ID] = draft.familyId
        savedState[REQUEST_ID] = draft.requestId.takeIf { pending != null || photos.size == draft.photos.size }
        savedState[PENDING_REQUEST] = pending?.let { Json.encodeToString(CreateMomentRequest.serializer(), it) }
        saveMedia(draft.uploadedMedia.filterKeys { uri -> photos.any { it.uri == uri } })
        val pendingFix = if (pending?.lat != null && pending.lon != null) LocationFix(pending.lat, pending.lon, null) else null
        val place = pendingFix?.let { PlaceState.Attached(it, precise = false) } ?: PlaceState.Off
        update {
            it.copy(
                photos = photos,
                selected = draft.selected.coerceIn(0, (photos.size - 1).coerceAtLeast(0)),
                caption = draft.caption.take(CAPTION_MAX_LENGTH),
                place = place,
                customPlaceName = pending?.placeName.takeIf { pendingFix != null },
                hasUnconfirmedPost = pending != null,
                post = if (pending != null) PostState.Failed("This moment may already be posted. Tap Post to confirm it.") else PostState.Idle,
                message = when {
                    pending == null && draft.placeWasOn -> "Draft restored without its location. Turn on Add location to share where it was taken."
                    photos.size < draft.photos.size -> "Draft restored. Some photos are no longer on this device."
                    else -> null
                },
            )
        }
    }

    private fun restore(): CaptureUiState {
        val uris = savedState.get<ArrayList<String>>(PHOTO_URIS).orEmpty()
        val takenAt = savedState.get<LongArray>(PHOTO_TAKEN_AT) ?: LongArray(0)
        val rotations = savedState.get<IntArray>(PHOTO_ROTATIONS) ?: IntArray(0)
        val photos = uris.zip(takenAt.toList()) { uri, at -> CapturedPhoto(uri, at) }
            .mapIndexed { index, photo -> photo.copy(rotation = rotations.getOrElse(index) { 0 }, crop = restoredCrop(index)) }
        val lat = savedState.get<Double>(FIX_LAT)
        val lon = savedState.get<Double>(FIX_LON)
        val place = when {
            savedState.get<Boolean>(PLACE_ON) != true -> PlaceState.Off
            lat != null && lon != null -> PlaceState.Attached(
                LocationFix(lat, lon, savedState.get<Float>(FIX_ACCURACY)),
                savedState.get<Boolean>(PRECISE) ?: false,
            )
            photos.isEmpty() -> PlaceState.Waiting
            else -> PlaceState.Failed("Getting the location was interrupted.")
        }
        return CaptureUiState(
            photos = photos,
            selected = (savedState.get<Int>(SELECTED) ?: 0).coerceIn(0, (photos.size - 1).coerceAtLeast(0)),
            caption = savedState.get<String>(CAPTION).orEmpty(),
            place = place,
            customPlaceName = savedState.get<String>(CUSTOM_PLACE_NAME).takeIf { place is PlaceState.Attached },
            hasUnconfirmedPost = savedState.get<String>(PENDING_REQUEST) != null,
            post = if (savedState.get<Boolean>(HANDED_OFF) == true) PostState.Queued
            else if (savedState.get<String>(PENDING_REQUEST) != null) PostState.Failed("This moment may already be posted. Tap Post to confirm it.") else PostState.Idle,
        )
    }

    private fun restoredCrop(index: Int): PhotoCrop? {
        val crops = savedState.get<FloatArray>(PHOTO_CROPS) ?: return null
        val at = index * 4
        if (at + 3 >= crops.size || crops[at].isNaN()) return null
        return PhotoCrop(crops[at], crops[at + 1], crops[at + 2], crops[at + 3])
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 15_000L
        const val PENDING_URI = "pendingUri"
        const val PHOTO_URIS = "photoUris"
        const val SELECTED = "selectedPhoto"
        const val PHOTO_ROTATIONS = "photoRotations"
        const val PHOTO_CROPS = "photoCrops"
        const val RETAKE_URI = "retakeUri"
        const val PHOTO_TAKEN_AT = "photosTakenAt"
        const val CAPTION = "caption"
        const val PLACE_ON = "placeOn"
        const val PRECISE = "precise"
        const val FIX_LAT = "fixLat"
        const val FIX_LON = "fixLon"
        const val FIX_ACCURACY = "fixAccuracy"
        const val CUSTOM_PLACE_NAME = "customPlaceName"
        const val PENDING_REQUEST = "pendingMomentRequest"
        const val REQUEST_ID = "requestId"
        const val UPLOADED_URIS = "uploadedUris"
        const val UPLOADED_IDS = "uploadedIds"
        const val FAMILY_ID = "familyId"
        const val HANDED_OFF = "handedOffToOutbox"
    }
}
