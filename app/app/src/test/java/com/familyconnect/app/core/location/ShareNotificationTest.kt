package com.familyconnect.app.core.location

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(ShareNotificationText("Sharing your location", "Until 10:45 · Last sent 10:12"), text(active))
        assertEquals("Until 10:45", text(active.copy(lastSentAt = null)).text)
    }

    @Test fun saysWhenTheLocationOrTheServerIsUnavailable() {
        assertEquals(
            "Can't get your location. Still trying.",
            text(active.copy(publishError = PublishErrorKind.LocationUnavailable)).text,
        )
        assertEquals("Can't reach the server. Still trying.", text(active.copy(publishError = PublishErrorKind.Uncertain)).text)
    }

    @Test fun permanentErrorsKeepTheirOwnMessage() {
        val failed = active.copy(publishError = PublishErrorKind.UpdateRequired, warningMessage = "Update the app to keep sharing your location.")
        assertEquals("Update the app to keep sharing your location.", text(failed).text)
    }

    @Test fun stoppingShowsFromTheTapUntilTheAnswer() {
        assertEquals("Stopping location sharing", text(active, stopRequested = true).title)
        assertEquals("Stopping location sharing", text(LocationSharingState.Stopping("share-1", active.expiresAt)).title)
    }

    @Test fun onlyAnUnconfirmedStopAndLostPermissionLeaveANotification() {
        assertEquals("Sharing stopped on this phone", endNotificationText(BackgroundEnd.StopUnconfirmed)?.title)
        assertEquals(PERMISSION_LOST_MESSAGE, endNotificationText(BackgroundEnd.PermissionLost)?.text)
        assertNull(endNotificationText(BackgroundEnd.Stopped))
        assertNull(endNotificationText(BackgroundEnd.ShareEnded))
        assertNull(endNotificationText(BackgroundEnd.NotificationsOff))
    }
}
