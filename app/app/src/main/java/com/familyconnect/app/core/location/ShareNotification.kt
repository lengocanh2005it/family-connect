package com.familyconnect.app.core.location

import android.content.Context
import com.familyconnect.app.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ShareNotificationText(val title: String, val text: String?)

internal fun shareNotificationText(
    context: Context,
    state: LocationSharingState,
    stopRequested: Boolean,
    zone: ZoneId,
): ShareNotificationText {
    if (stopRequested || state is LocationSharingState.Stopping) {
        return ShareNotificationText(context.getString(R.string.notification_stopping_title), null)
    }
    val active = state as? LocationSharingState.Active
        ?: return ShareNotificationText(context.getString(R.string.notification_location_sharing_title), null)
    val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    val text = when (active.publishError) {
        null -> listOfNotNull(
            context.getString(R.string.notification_until, time.format(active.expiresAt)),
            active.lastSentAt?.let { context.getString(R.string.notification_last_sent, time.format(it)) },
        ).joinToString(" · ")
        PublishErrorKind.LocationUnavailable -> context.getString(R.string.notification_cant_get_location)
        PublishErrorKind.Uncertain -> context.getString(R.string.notification_cant_reach_server)
        else -> active.publishError?.let { context.getString(it.warningTextResId()) }
            ?: active.warningMessage // legacy fallback for old persisted states
    }
    return ShareNotificationText(context.getString(R.string.notification_location_sharing_title), text)
}

internal fun endNotificationText(context: Context, end: BackgroundEnd): ShareNotificationText? = when (end) {
    BackgroundEnd.StopUnconfirmed -> ShareNotificationText(
        context.getString(R.string.notification_sharing_stopped_phone),
        context.getString(R.string.notification_sharing_stopped_phone_text),
    )
    BackgroundEnd.PermissionLost -> ShareNotificationText(
        context.getString(R.string.notification_location_sharing_stopped),
        context.getString(R.string.warning_permission_lost),
    )
    else -> null
}
