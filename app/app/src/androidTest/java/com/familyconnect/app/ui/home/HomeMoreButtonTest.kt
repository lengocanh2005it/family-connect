package com.familyconnect.app.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeMoreButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun choosingAnEntryOpensItAndClosesThePopover() {
        var albums = 0
        var help = 0
        compose.setContent { MaterialTheme { HomeMoreButton(onAlbums = { albums++ }, onHelp = { help++ }) } }
        compose.onNodeWithText("Ask for help").assertDoesNotExist()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Albums").assertIsDisplayed()
        compose.onNodeWithText("Ask for help").performClick()
        assertEquals(1, help)
        assertEquals(0, albums)
        compose.onNodeWithText("Ask for help").assertDoesNotExist()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Albums").performClick()
        assertEquals(1, albums)
    }
}
