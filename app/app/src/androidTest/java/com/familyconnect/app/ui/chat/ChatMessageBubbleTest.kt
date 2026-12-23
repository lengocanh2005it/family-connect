package com.familyconnect.app.ui.chat

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.chat.components.ChatMessageBubble
import com.familyconnect.app.ui.common.model.UiText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatMessageBubbleTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")
    private val help = ChatMessage(
        id = "1", clientMessageId = "c1", text = "Please call me", isMine = false, createdAt = null,
        status = MessageStatus.SENT, senderId = "huy", location = location, isHelp = true,
    )

    private fun render(message: ChatMessage, placeName: String? = null, onOpen: () -> Unit = {}) = compose.setContent {
        MaterialTheme {
            ChatMessageBubble(message, Sender("Huy", known = true), showsAvatarColumn = true, onRetry = {}, onOpenSnapshot = onOpen, placeName = placeName)
        }
    }

    @Test fun helpShowsItsMarkerTextAndPlaceAndOpensTheMap() {
        var opens = 0
        render(help, placeName = "Ben Nghe, District 1", onOpen = { opens++ })
        compose.onNodeWithText(context.getString(R.string.chat_help_request)).assertIsDisplayed()
        compose.onNodeWithText("Please call me").assertIsDisplayed()
        compose.onNodeWithText("10.50000", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Ben Nghe, District 1").performClick()
        assertEquals(1, opens)
    }

    @Test fun helpWithoutALocationStillHasItsMarker() {
        render(help.copy(location = null))
        compose.onNodeWithText(context.getString(R.string.chat_help_request)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.chat_shared_location)).assertDoesNotExist()
    }

    @Test fun sharedLocationWithoutAPlaceNameStillOpensTheMap() {
        var opens = 0
        render(help.copy(isHelp = false), onOpen = { opens++ })
        compose.onNodeWithText(context.getString(R.string.chat_help_request)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.chat_shared_location)).performClick()
        assertEquals(1, opens)
    }

    @Test fun anExistingPhotoBodyUsesTheReaderLanguage() {
        val photo = help.copy(
            isHelp = false,
            location = null,
            text = LEGACY_PHOTO_BODY,
            placeholder = UiText(R.string.chat_photo_message),
        )
        render(photo)
        compose.onNodeWithText(context.getString(R.string.chat_photo_message)).assertIsDisplayed()
    }

    @Test fun anUnknownMessageTypeUsesItsAppMessage() {
        render(help.copy(isHelp = false, location = null, text = "", placeholder = UiText(R.string.chat_unsupported_message)))
        compose.onNodeWithText(context.getString(R.string.chat_unsupported_message)).assertIsDisplayed()
    }

    @Test fun aTextMessageThatLooksLikeALocationLabelKeepsTheSendersWords() {
        val typedText = "Shared a location"
        render(help.copy(isHelp = false, location = null, text = typedText))
        compose.onNodeWithText(typedText).assertIsDisplayed()
    }
}
