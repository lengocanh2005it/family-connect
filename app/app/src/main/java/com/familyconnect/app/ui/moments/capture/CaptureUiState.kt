package com.familyconnect.app.ui.moments.capture

import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.ui.common.model.UiText

internal data class CaptureUiState(
    val photos: List<CapturedPhoto> = emptyList(),
    val selected: Int = 0,
    val caption: String = "",
    val place: PlaceState = PlaceState.Off,
    val customPlaceName: String? = null,
    val message: UiText? = null,
    val post: PostState = PostState.Idle,
    val hasUnconfirmedPost: Boolean = false,
) {
    val isPosting: Boolean get() = post is PostState.Uploading || post == PostState.Creating

    val photo: CapturedPhoto? get() = photos.getOrNull(selected)

    val canEdit: Boolean get() = !isPosting && !hasUnconfirmedPost && post != PostState.Posted && post != PostState.Queued

    val canAddPhoto: Boolean get() = photos.size < MAX_PHOTOS && canEdit
}

internal const val CAPTION_MAX_LENGTH = 500

internal const val PLACE_NAME_MAX_LENGTH = 200

internal const val MAX_PHOTOS = 10

internal data class CapturedPhoto(
    val uri: String,
    val takenAtMillis: Long,
    val rotation: Int = 0,
    val crop: PhotoCrop? = null,
)

internal sealed interface PlaceState {
    data object Off : PlaceState

    data object Waiting : PlaceState

    data object Locating : PlaceState

    data class Attached(val fix: LocationFix, val precise: Boolean) : PlaceState

    data class Failed(val message: UiText) : PlaceState
}

internal sealed interface PostState {
    data object Idle : PostState

    data class Uploading(val progress: Float) : PostState

    data object Creating : PostState

    data class Failed(val message: UiText) : PostState

    data object Posted : PostState

    data object Queued : PostState
}
