package com.familyconnect.app.ui.inbox

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InboxContentTest {
    @get:Rule val compose = createComposeRule()
    private var opened: String? = null
    private var markedRead = 0
    private var retries = 0

    private fun render(state: InboxUiState) = compose.setContent {
        MaterialTheme { InboxContent(state, {}, { opened = it }, { markedRead++ }, {}, { retries++ }) }
    }

    @Test fun rowsAreGroupedByDayAndOnlyHelpIsHighlighted() {
        val now = Instant.now()
        render(InboxUiState.Content(listOf(
            InboxItem("help", "Huy asked for help", "In the family chat", now, true, NotificationType.HELP_REQUESTED),
            InboxItem("join", "Lan joined the family", null, now.minusSeconds(3 * 86_400), false, NotificationType.MEMBER_JOINED),
        ), canLoadMore = false))
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Earlier").assertIsDisplayed()
        compose.onAllNodesWithTag("inbox_help_icon", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription("Unread. Huy asked for help", substring = true).performClick()
        assertEquals("help", opened)
        compose.onNodeWithText("Mark all read").performClick()
        assertEquals(1, markedRead)
    }

    @Test fun emptyInboxExplainsWhatWillShowUp() {
        render(InboxUiState.Empty)
        compose.onNodeWithText("No notifications yet").assertIsDisplayed()
        compose.onNodeWithText("Mark all read").assertDoesNotExist()
    }

    @Test fun failedInboxOffersRetry() {
        render(InboxUiState.Error("Couldn't reach the server."))
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }
}
