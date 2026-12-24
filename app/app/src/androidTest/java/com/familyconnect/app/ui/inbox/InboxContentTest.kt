package com.familyconnect.app.ui.inbox

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InboxContentTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var opened: String? = null
    private var markedRead = 0
    private var retries = 0

    private fun render(state: InboxUiState) = compose.setContent {
        MaterialTheme { InboxContent(state, {}, { opened = it }, { markedRead++ }, {}, { retries++ }) }
    }

    @Test fun rowsAreGroupedByDayAndOnlyHelpIsHighlighted() {
        val now = Instant.now()
        render(InboxUiState.Content(listOf(
            InboxItem("help", UiText(R.string.inbox_asked_for_help, "Huy"), UiText(R.string.inbox_in_family_chat), now, true, NotificationType.HELP_REQUESTED),
            InboxItem("join", UiText(R.string.inbox_joined_family, "Lan"), null, now.minusSeconds(3 * 86_400), false, NotificationType.MEMBER_JOINED),
        ), canLoadMore = false))
        compose.onNodeWithText(context.getString(R.string.inbox_today)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.inbox_earlier)).assertIsDisplayed()
        compose.onAllNodesWithTag("inbox_help_icon", useUnmergedTree = true).assertCountEquals(1)
        val rowDescription = "${context.getString(R.string.inbox_unread)}. ${context.getString(R.string.inbox_asked_for_help, "Huy")}"
        compose.onNodeWithContentDescription(rowDescription, substring = true).performClick()
        assertEquals("help", opened)
        compose.onNodeWithText(context.getString(R.string.inbox_mark_all_read)).performClick()
        assertEquals(1, markedRead)
    }

    @Test fun emptyInboxExplainsWhatWillShowUp() {
        render(InboxUiState.Empty)
        compose.onNodeWithText(context.getString(R.string.inbox_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.inbox_mark_all_read)).assertDoesNotExist()
    }

    @Test fun failedInboxOffersRetry() {
        render(InboxUiState.Error(UiText(R.string.chat_error_network)))
        compose.onNodeWithText(context.getString(R.string.inbox_try_again)).performClick()
        assertEquals(1, retries)
    }
}
