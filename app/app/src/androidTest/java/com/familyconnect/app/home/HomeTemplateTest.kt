package com.familyconnect.app.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeTemplateTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun signIn() {
        compose.runOnUiThread { compose.activity.authSession.signOut() }
        compose.onNodeWithText("Sign in").performClick()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test fun messagesDismissAndReopen() {
        compose.onNodeWithContentDescription("Tin nhắn").performClick()
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
        compose.onNodeWithText("Lorem ipsum 01").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
<<<<<<< Updated upstream
        compose.onNodeWithText("connect").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tin nhắn").performClick()
=======
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.runOnIdle {
            org.junit.Assert.assertSame(originalMap, compose.activity.window.decorView.findViewWithTag("home-map"))
        }
        compose.onNodeWithContentDescription("Messages").performClick()
>>>>>>> Stashed changes
        compose.onNodeWithTag("conversation-list").assertIsDisplayed()
    }

    @Test fun createGroupKeepsFormButCannotSubmit() {
        compose.onNodeWithContentDescription("Tin nhắn").performClick()
        compose.onNodeWithContentDescription("Thêm liên hệ").performClick()
        compose.onNodeWithText("Tạo nhóm").performClick()
        compose.onNodeWithContentDescription("Tên nhóm *").performTextInput("Family")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        compose.onNodeWithText("Tạo nhóm · 1 thành viên").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithText("Kết nối mới").assertIsDisplayed()
    }

    @Test fun cameraBackReturnsToFeed() {
        compose.onNodeWithContentDescription("Bản tin").performClick()
        compose.onNodeWithContentDescription("Đăng bài viết").performClick()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("Bản tin").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }
}
