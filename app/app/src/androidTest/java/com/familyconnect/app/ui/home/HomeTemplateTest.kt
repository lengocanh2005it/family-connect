package com.familyconnect.app.ui.home

import com.familyconnect.app.R
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        val settings = compose.activity.getString(R.string.home_settings)
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription(settings).isDisplayed() }
        compose.onNodeWithContentDescription(settings).assertIsDisplayed()
    }

    @Test fun messagesDismissAndReopen() {
        var originalMap: org.maplibre.android.maps.MapView? = null
        compose.runOnIdle { originalMap = compose.activity.window.decorView.findViewWithTag("home-map") }
        org.junit.Assert.assertNotNull(originalMap)
        compose.onNodeWithText(compose.activity.getString(R.string.home_map_attribution)).assertIsDisplayed()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_messages)).performClick()
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_settings)).assertIsDisplayed()
        compose.runOnIdle {
            org.junit.Assert.assertSame(originalMap, compose.activity.window.decorView.findViewWithTag("home-map"))
        }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_messages)).performClick()
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
    }

    @Test fun cameraBackReturnsToFeed() {
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_feed)).performClick()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_create_post)).performClick()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText(compose.activity.getString(R.string.home_feed)).assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.home_settings)).assertIsDisplayed()
    }
}
