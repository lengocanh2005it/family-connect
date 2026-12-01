package com.familyconnect.app.ui.moments.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.drafts.Drafts
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentPlaceDto
import com.familyconnect.app.repository.momentsrepository.MomentsOutbox
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.QueuedPhoto
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A picked photo, already downscaled to JPEG. [mediaId] is set once the upload worked, so a retry skips it. */
internal class DraftPhoto(val key: String, val jpeg: ByteArray, val mediaId: String? = null)

internal sealed interface PostStatus {
    data object Editing : PostStatus
    data object Posting : PostStatus
    data class Failed(val message: String) : PostStatus
    data object Posted : PostStatus

    /** Offline: saved in the outbox, posted with the same requestId once online (#41). */
    data object Queued : PostStatus
}

internal data class CaptureUiState(
    val photos: List<DraftPhoto> = emptyList(),
    val caption: String = "",
    /** Typed by the author. Empty means no place; the current location is never attached (F13). */
    val placeLabel: String = "",
    val status: PostStatus = PostStatus.Editing,
    val notice: String? = null,
) {
    val canPost get() = photos.isNotEmpty() && (status == PostStatus.Editing || status is PostStatus.Failed) &&
        caption.trim().length <= MAX_CAPTION && placeLabel.trim().length <= MAX_PLACE

    companion object {
        const val MAX_PHOTOS = 10
        const val MAX_CAPTION = 2000
        const val MAX_PLACE = 120
        const val MAX_PHOTO_BYTES = 10 * 1024 * 1024
    }
}

/**
 * Create Moment (F12, F13): upload each photo once, then create the moment with one `requestId`
 * that every retry reuses, so a double tap or a retry never makes a second moment.
 */
@HiltViewModel
internal class CaptureViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val drafts: Drafts,
    private val outbox: MomentsOutbox,
) : ViewModel() {
    private val _state = MutableStateFlow(CaptureUiState())
    val state = _state.asStateFlow()

    init { keepCaptionDraft() }

    /**
     * F21 (W3-H2): the caption is saved to Room as it is typed and restored after the app is killed.
     * Only the text is kept: photos and the place label are not, so a restored draft never shares a
     * place until the user types it again.
     */
    private fun keepCaptionDraft() {
        viewModelScope.launch {
            val saved = drafts.load(Drafts.MOMENT)
            if (saved.isNotEmpty() && _state.value.caption.isEmpty()) updateCaption(saved)
            _state.map { it.caption }.distinctUntilChanged().collectLatest { drafts.save(Drafts.MOMENT, it) }
        }
    }

    fun updateCaption(value: String) = _state.update { it.copy(caption = value) }
    fun updatePlace(value: String) = _state.update { it.copy(placeLabel = value) }
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Adds encoded photos up to ten. Empty or over-10 MB photos are skipped with a notice. */
    fun addPhotos(jpegs: List<ByteArray>) {
        if (_state.value.status == PostStatus.Posting) return
        val usable = jpegs.filter { it.isNotEmpty() && it.size <= CaptureUiState.MAX_PHOTO_BYTES }
        _state.update { current ->
            val room = CaptureUiState.MAX_PHOTOS - current.photos.size
            val added = usable.take(room).map { DraftPhoto(UUID.randomUUID().toString(), it) }
            val notice = when {
                usable.size < jpegs.size -> "Some photos could not be used."
                usable.size > room -> "A moment has at most ${CaptureUiState.MAX_PHOTOS} photos."
                else -> null
            }
            current.copy(photos = current.photos + added, notice = notice)
        }
        newRequest()
    }

    fun removePhoto(key: String) {
        if (_state.value.status == PostStatus.Posting) return
        _state.update { it.copy(photos = it.photos.filterNot { photo -> photo.key == key }) }
        newRequest()
    }

    /** Post, or retry after a failure with the same requestId and without re-uploading. */
    fun post() {
        if (!_state.value.canPost) return
        _state.update { it.copy(status = PostStatus.Posting) }
        viewModelScope.launch {
            val familyId = savedState.get<String>(FAMILY_ID) ?: when (val context = repository.context()) {
                is ApiResult.Failure -> return@launch fail(context.error)
                is ApiResult.Success -> context.value?.familyId ?: return@launch fail(null, "Join a family to post a moment.")
            }.also { savedState[FAMILY_ID] = it }
            for (photo in _state.value.photos.filter { it.mediaId == null }) {
                when (val upload = repository.uploadPhoto(familyId, photo.jpeg)) {
                    is ApiResult.Failure -> return@launch if (upload.error == ApiError.Network) queue(familyId) else fail(upload.error)
                    is ApiResult.Success -> _state.update { current ->
                        current.copy(photos = current.photos.map { if (it.key == photo.key) DraftPhoto(it.key, it.jpeg, upload.value) else it })
                    }
                }
            }
            when (val created = repository.create(familyId, request())) {
                is ApiResult.Failure -> if (created.error == ApiError.Network) queue(familyId) else fail(created.error)
                is ApiResult.Success -> done(PostStatus.Posted)
            }
        }
    }

    private fun request(): CreateMomentRequest {
        val draft = _state.value
        return CreateMomentRequest(
            requestId = requestId(),
            mediaIds = draft.photos.mapNotNull { it.mediaId },
            caption = draft.caption.trim().ifEmpty { null },
            place = draft.placeLabel.trim().ifEmpty { null }?.let { MomentPlaceDto(it, null, null) },
        )
    }

    /** Offline: the outbox keeps the photos not uploaded yet and posts with the same requestId later. */
    private suspend fun queue(familyId: String) {
        outbox.post(familyId, request(), _state.value.photos.map { QueuedPhoto(it.mediaId, it.jpeg) })
        done(PostStatus.Queued)
    }

    private suspend fun done(status: PostStatus) {
        _state.update { it.copy(status = status, caption = "") }
        drafts.save(Drafts.MOMENT, "")
    }

    private fun fail(error: ApiError?, message: String = error.postMessage()) =
        _state.update { it.copy(status = PostStatus.Failed(message)) }

    /** The requestId of the current draft: kept across retries and process death, new when the photos change. */
    private fun requestId(): String =
        savedState.get<String>(REQUEST_ID) ?: UUID.randomUUID().toString().also { savedState[REQUEST_ID] = it }

    private fun newRequest() { savedState.remove<String>(REQUEST_ID) }

    companion object {
        const val FAMILY_ID = "familyId"
        private const val REQUEST_ID = "requestId"
    }
}

private fun ApiError?.postMessage(): String = when {
    this == ApiError.Network -> "Not posted: no connection. Tap Post to retry."
    this is ApiError.Unexpected && status == 413 -> "A photo is too large."
    this is ApiError.Unexpected && status == 415 -> "A photo is not a JPEG, PNG or WebP image."
    this is ApiError.Unexpected && status == 409 -> "These photos are already in another moment."
    else -> "Not posted. Tap Post to retry."
}
