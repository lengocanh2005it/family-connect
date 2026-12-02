package com.familyconnect.app.ui.moments.capture

import com.familyconnect.app.core.location.LocationFix

internal data class CaptureUiState(
    val photo: CapturedPhoto? = null,
    val caption: String = "",
    val place: PlaceState = PlaceState.Off,
    val message: String? = null,
)

internal const val CAPTION_MAX_LENGTH = 500

internal data class CapturedPhoto(val uri: String, val takenAtMillis: Long)

internal sealed interface PlaceState {
    data object Off : PlaceState

    data object Waiting : PlaceState

    data object Locating : PlaceState

    data class Attached(val fix: LocationFix, val precise: Boolean) : PlaceState

    data class Failed(val message: String) : PlaceState
}
