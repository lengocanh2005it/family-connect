package com.familyconnect.app.core.location

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        val result = text(active)
        assertEquals(UiText(R.string.notification_location_sharing_title), result.title)
        assertEquals(
            listOf(
                UiText(R.string.notification_until, "10:45"),
                UiText(R.string.notification_last_sent, "10:12"),
            ),
            result.textParts,
        )

        val noLastSent = text(active.copy(lastSentAt = null))
        assertEquals(
            listOf(UiText(R.string.notification_until, "10:45")),
            noLastSent.textParts,
        )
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
        assertEquals(
            listOf(
                UiText(R.string.notification_until, "10:45"),
                UiText(R.string.notification_last_sent, "10:12"),
            ),
            result.textParts,
        )
    }

    @Test fun decodesAStateSavedWithoutTheNewStopErrorField() {
        val savedByMain = """{"shareId":"share-1","familyId":"family-1","expiresAt":"2026-11-28T10:45:00Z","lastSeq":1,"lastSentAt":null,"warningMessage":"Couldn't stop sharing. Tap Stop again to retry.","stopPending":true}"""
        val restored = Json.decodeFromString(LocationSharingState.Active.serializer(), savedByMain)

        assertNotNull(restored.warningMessage)
        assertNull(restored.publishError)
        assertNull(restored.stopError)
        assertNull(restored.stopErrorTextResId())
    }

    @Test fun stopWarningsUseTheirTypedErrorResources() {
        assertEquals(
            R.string.share_stop_update_required,
            active.copy(stopError = PublishErrorKind.UpdateRequired).stopErrorTextResId(),
        )
        assertEquals(
            R.string.share_stop_unauthorized,
            active.copy(stopError = PublishErrorKind.Unauthorized).stopErrorTextResId(),
        )
        assertEquals(
            R.string.share_stop_failed,
            active.copy(stopError = PublishErrorKind.Uncertain).stopErrorTextResId(),
        )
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
