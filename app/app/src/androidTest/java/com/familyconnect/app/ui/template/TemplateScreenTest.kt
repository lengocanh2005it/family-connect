package com.familyconnect.app.ui.template

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.ui.MainActivity
import org.junit.Rule
import org.junit.rules.RuleChain
import com.familyconnect.app.testing.SignedInSessionRule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateScreenTest {
    val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(SignedInSessionRule()).around(compose)

    @Test fun sampleShowsAllOutcomesAndReturnsToExistingSettingsAndMap() {
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription("Settings").isDisplayed() }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("State demo").performClick()
        compose.onNodeWithText("Choose a result to load sample data.").assertIsDisplayed()
        compose.onNodeWithText("Load transient error").performClick()
        awaitText("Unable to load data. Please try again.")
        compose.onNodeWithText("Choose a result to load sample data.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        awaitText("Consectetur adipiscing elit.")
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("Load transient error").performClick()
        awaitText("Retry")
        compose.onNodeWithText("Consectetur adipiscing elit.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        awaitText("Consectetur adipiscing elit.")
        compose.waitUntil(5_000) { !compose.onNodeWithContentDescription("Loading").isDisplayed() }
        compose.onNodeWithText("Load empty").performClick()
        awaitText("No sample data yet.")
        compose.onNodeWithText("Load content").performClick()
        awaitText("Consectetur adipiscing elit.")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Privacy")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription("Settings").isDisplayed() }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onNodeWithText(text).isDisplayed() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }
}
