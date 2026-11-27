package com.familyconnect.app.template

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateScreenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun sampleShowsAllOutcomesAndReturnsToExistingSettingsAndMap() {
        compose.runOnUiThread { compose.activity.authSession.signOut() }
        compose.onNodeWithText("Sign in").performClick()
        compose.onNodeWithContentDescription("Cài đặt").performClick()
        compose.onNodeWithText("Màn mẫu trạng thái").performClick()
        compose.onNodeWithText("Chọn một kết quả để tải dữ liệu mẫu.").assertIsDisplayed()
        compose.onNodeWithText("Tải lỗi tạm thời").performClick()
        awaitText("Không thể tải dữ liệu. Hãy thử lại.")
        compose.onNodeWithText("Chọn một kết quả để tải dữ liệu mẫu.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        awaitText("Consectetur adipiscing elit.")
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("Tải lỗi tạm thời").performClick()
        awaitText("Retry")
        compose.onNodeWithText("Consectetur adipiscing elit.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        awaitText("Consectetur adipiscing elit.")
        compose.waitUntil(5_000) { !compose.onNodeWithContentDescription("Loading").isDisplayed() }
        compose.onNodeWithText("Tải Empty").performClick()
        awaitText("Chưa có dữ liệu mẫu.")
        compose.onNodeWithText("Tải Content").performClick()
        awaitText("Consectetur adipiscing elit.")
<<<<<<< Updated upstream
        compose.onNodeWithContentDescription("Quay lại").performClick()
        awaitText("Quyền riêng tư")
        compose.onNodeWithContentDescription("Quay lại").performClick()
        awaitText("connect")
=======
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Privacy")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription("Settings").isDisplayed() }
>>>>>>> Stashed changes
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onNodeWithText(text).isDisplayed() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }
}
