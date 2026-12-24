package com.familyconnect.app.ui.common.model

import com.familyconnect.app.R
import com.familyconnect.app.core.outbox.RoomMessageOutbox

internal fun outboxFailureText(reason: String?): UiText = when (reason) {
    "The server did not accept it." -> UiText(R.string.messages_outbox_not_accepted)
    "Update the app before retrying this message." -> UiText(R.string.messages_outbox_message_update)
    "Update the app before retrying this check-in." -> UiText(R.string.messages_outbox_check_in_update)
    "Update the app before retrying this post." -> UiText(R.string.messages_outbox_post_update)
    "Gave up after ${RoomMessageOutbox.MAX_ATTEMPTS} attempts." ->
        UiText.plural(R.plurals.messages_outbox_message_retries_exhausted, RoomMessageOutbox.MAX_ATTEMPTS, RoomMessageOutbox.MAX_ATTEMPTS)
    "Not posted after ${RoomMessageOutbox.MAX_ATTEMPTS} attempts." ->
        UiText.plural(R.plurals.messages_outbox_post_retries_exhausted, RoomMessageOutbox.MAX_ATTEMPTS, RoomMessageOutbox.MAX_ATTEMPTS)
    "A photo of this post is no longer on the device. Take it again to post." ->
        UiText(R.string.messages_outbox_photo_missing)
    "This post could not be read. Create it again." -> UiText(R.string.messages_outbox_post_unreadable)
    else -> UiText(R.string.messages_outbox_not_accepted)
}
