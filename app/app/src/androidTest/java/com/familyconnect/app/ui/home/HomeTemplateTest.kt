package com.familyconnect.app.ui.home

import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.ui.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import com.familyconnect.app.testing.SignedInSessionRule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeTemplateTest {
    val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(SignedInSessionRule()).around(compose)

    @Before fun signIn() {
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription("Settings").isDisplayed() }
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test fun messagesDismissAndReopen() {
        var originalMap: org.maplibre.android.maps.MapView? = null
        compose.runOnIdle { originalMap = compose.activity.window.decorView.findViewWithTag("home-map") }
        org.junit.Assert.assertNotNull(originalMap)
        compose.onNodeWithText("© OpenMapTiles · © OpenStreetMap contributors").assertIsDisplayed()
        compose.onNodeWithContentDescription("Messages").performClick()
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
        compose.onNodeWithText("Lorem ipsum 01").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.runOnIdle {
            org.junit.Assert.assertSame(originalMap, compose.activity.window.decorView.findViewWithTag("home-map"))
        }
        compose.onNodeWithContentDescription("Messages").performClick()
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
    }

    @Test fun createGroupKeepsFormButCannotSubmit() {
        compose.onNodeWithContentDescription("Messages").performClick()
        compose.onNodeWithContentDescription("Add contact").performClick()
        compose.onNodeWithText("Create group").performClick()
        compose.onNodeWithContentDescription("Group name *").performTextInput("Family")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        compose.onNodeWithTag("page-list").performScrollToNode(hasText("Create group · 1 member"))
        compose.onNodeWithText("Create group · 1 member").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("New connection").assertIsDisplayed()
    }

    @Test fun cameraBackReturnsToFeed() {
        compose.onNodeWithContentDescription("Feed").performClick()
        compose.onNodeWithContentDescription("Create post").performClick()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("Feed").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }
}
