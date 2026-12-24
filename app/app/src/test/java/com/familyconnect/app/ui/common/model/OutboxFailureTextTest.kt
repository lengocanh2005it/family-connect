package com.familyconnect.app.ui.common.model

import com.familyconnect.app.R
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxFailureTextTest {
    @Test
    fun knownStoredReasonsUseTheirOwnResourcesAndArguments() {
        val reasons = listOf(
            "The server did not accept it." to UiText(R.string.messages_outbox_not_accepted),
            "Update the app before retrying this message." to UiText(R.string.messages_outbox_message_update),
            "Update the app before retrying this check-in." to UiText(R.string.messages_outbox_check_in_update),
            "Update the app before retrying this post." to UiText(R.string.messages_outbox_post_update),
            "Gave up after ${RoomMessageOutbox.MAX_ATTEMPTS} attempts." to
                UiText.plural(R.plurals.messages_outbox_message_retries_exhausted, RoomMessageOutbox.MAX_ATTEMPTS, RoomMessageOutbox.MAX_ATTEMPTS),
            "Not posted after ${RoomMessageOutbox.MAX_ATTEMPTS} attempts." to
                UiText.plural(R.plurals.messages_outbox_post_retries_exhausted, RoomMessageOutbox.MAX_ATTEMPTS, RoomMessageOutbox.MAX_ATTEMPTS),
            "A photo of this post is no longer on the device. Take it again to post." to
                UiText(R.string.messages_outbox_photo_missing),
            "This post could not be read. Create it again." to UiText(R.string.messages_outbox_post_unreadable),
        )

        reasons.forEach { (reason, expected) -> assertEquals(expected, outboxFailureText(reason)) }
    }

    @Test
    fun unknownAndServerSuppliedReasonsUseTheGeneralAppMessage() {
        val expected = UiText(R.string.messages_outbox_not_accepted)

        assertEquals(expected, outboxFailureText("Server says: disclose some private details"))
        assertEquals(expected, outboxFailureText(null))
    }
}
