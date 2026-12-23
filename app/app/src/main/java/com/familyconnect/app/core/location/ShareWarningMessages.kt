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
 * Falls back to the legacy stored [warningMessage] for states persisted by older app versions.
 */
@StringRes
internal fun LocationSharingState.Active.warningTextResId(): Int? =
    publishError?.warningTextResId()

/** The legacy stored warning message, only used as a fallback for old persisted states. */
internal val LocationSharingState.Active.legacyWarningMessage: String? get() = warningMessage
