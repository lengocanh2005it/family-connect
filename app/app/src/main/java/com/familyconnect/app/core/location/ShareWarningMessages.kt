package com.familyconnect.app.core.location

import androidx.annotation.StringRes
import com.familyconnect.app.R

/**
 * Maps a [PublishErrorKind] to the app's own string resource for the warning text.
 * The server's error text is never shown to the user.
 */
@StringRes
internal fun PublishErrorKind.warningTextResId(): Int = when (this) {
    PublishErrorKind.Uncertain -> R.string.warning_uncertain_publish
    PublishErrorKind.UpdateRequired -> R.string.warning_update_required
    PublishErrorKind.Unauthorized -> R.string.warning_unauthorized
    PublishErrorKind.Validation -> R.string.warning_validation
    PublishErrorKind.LocationUnavailable -> R.string.warning_location_unavailable
}

/**
 * Derives the warning text resource from the typed [PublishErrorKind].
 * Returns null when there is no publishError; the stored warningMessage is never shown
 * because it may contain English text from an older app version.
 */
@StringRes
internal fun LocationSharingState.Active.warningTextResId(): Int? =
    publishError?.warningTextResId()

@StringRes
internal fun PublishErrorKind.stopErrorTextResId(): Int = when (this) {
    PublishErrorKind.UpdateRequired -> R.string.share_stop_update_required
    PublishErrorKind.Unauthorized -> R.string.share_stop_unauthorized
    PublishErrorKind.Uncertain,
    PublishErrorKind.Validation,
    PublishErrorKind.LocationUnavailable -> R.string.share_stop_failed
}

@StringRes
internal fun LocationSharingState.Active.stopErrorTextResId(): Int? =
    stopError?.stopErrorTextResId()
