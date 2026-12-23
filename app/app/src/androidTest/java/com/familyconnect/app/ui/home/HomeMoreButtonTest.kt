package com.familyconnect.app.ui.home

import com.familyconnect.app.R
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeMoreButtonTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun choosingAnEntryOpensItAndClosesThePopover() {
        var albums = 0
        var help = 0
        compose.setContent { MaterialTheme { HomeMoreButton(onAlbums = { albums++ }, onHelp = { help++ }) } }
        val more = context.getString(R.string.home_more)
        val albumsText = context.getString(R.string.home_more_albums)
        val helpText = context.getString(R.string.home_more_help)
        compose.onNodeWithText(helpText).assertDoesNotExist()
        compose.onNodeWithContentDescription(more).performClick()
        compose.onNodeWithText(albumsText).assertIsDisplayed()
        compose.onNodeWithText(helpText).performClick()
        assertEquals(1, help)
        assertEquals(0, albums)
        compose.onNodeWithText(helpText).assertDoesNotExist()
        compose.onNodeWithContentDescription(more).performClick()
        compose.onNodeWithText(albumsText).performClick()
        assertEquals(1, albums)
    }
}
