package com.familyconnect.app.core.location

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Notification content as UiText values. [textParts] are joined with " · " when resolved
 * by the service, which also picks the language via ContextCompat.getContextForLanguage.
 */
internal data class ShareNotificationText(val title: UiText, val textParts: List<UiText> = emptyList())

internal fun shareNotificationText(
    state: LocationSharingState,
    stopRequested: Boolean,
    zone: ZoneId,
): ShareNotificationText {
    if (stopRequested || state is LocationSharingState.Stopping) {
        return ShareNotificationText(UiText(R.string.notification_stopping_title))
    }
    val active = state as? LocationSharingState.Active
        ?: return ShareNotificationText(UiText(R.string.notification_location_sharing_title))
    val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    val textParts = when (active.publishError) {
        null -> buildList {
            add(UiText(R.string.notification_until, time.format(active.expiresAt)))
            active.lastSentAt?.let { add(UiText(R.string.notification_last_sent, time.format(it))) }
        }
        PublishErrorKind.LocationUnavailable -> listOf(UiText(R.string.notification_cant_get_location))
        PublishErrorKind.Uncertain -> listOf(UiText(R.string.notification_cant_reach_server))
        else -> active.publishError?.let { listOf(UiText(it.warningTextResId())) } ?: emptyList()
    }
    return ShareNotificationText(UiText(R.string.notification_location_sharing_title), textParts)
}

internal fun endNotificationText(end: BackgroundEnd): ShareNotificationText? = when (end) {
    BackgroundEnd.StopUnconfirmed -> ShareNotificationText(
        UiText(R.string.notification_sharing_stopped_phone),
        listOf(UiText(R.string.notification_sharing_stopped_phone_text)),
    )
    BackgroundEnd.PermissionLost -> ShareNotificationText(
        UiText(R.string.notification_location_sharing_stopped),
        listOf(UiText(R.string.warning_permission_lost)),
    )
    else -> null
}
