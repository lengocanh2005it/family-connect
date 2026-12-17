package com.familyconnect.app.core.location

import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ShareNotificationText(val title: String, val text: String?)

internal fun shareNotificationText(
    state: LocationSharingState,
    stopRequested: Boolean,
    zone: ZoneId,
): ShareNotificationText {
    if (stopRequested || state is LocationSharingState.Stopping) return ShareNotificationText("Stopping location sharing", null)
    val active = state as? LocationSharingState.Active ?: return ShareNotificationText(SHARING_TITLE, null)
    val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    val text = when (active.publishError) {
        null -> listOfNotNull(
            "Until ${time.format(active.expiresAt)}",
            active.lastSentAt?.let { "Last sent ${time.format(it)}" },
        ).joinToString(" · ")
        PublishErrorKind.LocationUnavailable -> "Can't get your location. Still trying."
        PublishErrorKind.Uncertain -> "Can't reach the server. Still trying."
        else -> active.warningMessage
    }
    return ShareNotificationText(SHARING_TITLE, text)
}

internal fun endNotificationText(end: BackgroundEnd): ShareNotificationText? = when (end) {
    BackgroundEnd.StopUnconfirmed -> ShareNotificationText(
        "Sharing stopped on this phone",
        "Not confirmed by the server yet. Open Family Connect to retry.",
    )
    BackgroundEnd.PermissionLost -> ShareNotificationText("Location sharing stopped", PERMISSION_LOST_MESSAGE)
    else -> null
}

private const val SHARING_TITLE = "Sharing your location"
