package com.familyconnect.app.core.location

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareNotificationTest {
    private val active = LocationSharingState.Active(
        shareId = "share-1",
        familyId = "family-1",
        expiresAt = Instant.parse("2026-11-28T10:45:00Z"),
        lastSeq = 1,
        lastSentAt = Instant.parse("2026-11-28T10:12:00Z"),
    )

    private fun text(state: LocationSharingState, stopRequested: Boolean = false) =
        shareNotificationText(state, stopRequested, ZoneOffset.UTC)

    @Test fun showsTheEndAndTheLastSend() {
        val result = text(active)
        assertEquals(UiText(R.string.notification_location_sharing_title), result.title)
        assertEquals(2, result.textParts.size)
        assertEquals(R.string.notification_until, result.textParts[0].id)
        assertEquals(R.string.notification_last_sent, result.textParts[1].id)

        val noLastSent = text(active.copy(lastSentAt = null))
        assertEquals(1, noLastSent.textParts.size)
        assertEquals(R.string.notification_until, noLastSent.textParts[0].id)
    }

    @Test fun saysWhenTheLocationOrTheServerIsUnavailable() {
        assertEquals(
            listOf(UiText(R.string.notification_cant_get_location)),
            text(active.copy(publishError = PublishErrorKind.LocationUnavailable)).textParts,
        )
        assertEquals(
            listOf(UiText(R.string.notification_cant_reach_server)),
            text(active.copy(publishError = PublishErrorKind.Uncertain)).textParts,
        )
    }

    @Test fun permanentErrorsUseTheTypedWarning() {
        val failed = active.copy(publishError = PublishErrorKind.UpdateRequired)
        assertEquals(
            listOf(UiText(R.string.warning_update_required)),
            text(failed).textParts,
        )
    }

    @Test fun oldPersistedStateWithWarningMessageShowsNoText() {
        // A state saved by an older app version has a warningMessage but no publishError.
        // It must not show the stored English text; it shows the normal until/last-sent parts.
        val oldState = active.copy(warningMessage = "Update the app to keep sharing your location.")
        val result = text(oldState)
        // The text parts should be the until/last-sent parts, not the warningMessage
        assertEquals(2, result.textParts.size)
        assertEquals(R.string.notification_until, result.textParts[0].id)
        assertEquals(R.string.notification_last_sent, result.textParts[1].id)
    }

    @Test fun stoppingShowsFromTheTapUntilTheAnswer() {
        assertEquals(UiText(R.string.notification_stopping_title), text(active, stopRequested = true).title)
        assertEquals(
            UiText(R.string.notification_stopping_title),
            text(LocationSharingState.Stopping("share-1", active.expiresAt)).title,
        )
    }

    @Test fun onlyAnUnconfirmedStopAndLostPermissionLeaveANotification() {
        assertEquals(
            UiText(R.string.notification_sharing_stopped_phone),
            endNotificationText(BackgroundEnd.StopUnconfirmed)?.title,
        )
        assertEquals(
            listOf(UiText(R.string.warning_permission_lost)),
            endNotificationText(BackgroundEnd.PermissionLost)?.textParts,
        )
        assertNull(endNotificationText(BackgroundEnd.Stopped))
        assertNull(endNotificationText(BackgroundEnd.ShareEnded))
        assertNull(endNotificationText(BackgroundEnd.NotificationsOff))
    }
}
