package com.familyconnect.app.ui.home

import com.familyconnect.app.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PendingLocationNoticeTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun retryRemainsAvailableAfterTimePassesAndAfterAFailedAttempt() {
        val pending = mutableStateOf(true)
        var attempts = 0
        compose.setContent {
            if (pending.value) SharingStatusNotice(message = "Location update pending.", onRetry = {
                attempts++
                if (attempts == 2) pending.value = false
            })
        }
        compose.mainClock.advanceTimeBy(10_000)
        val retry = compose.onNodeWithText(context.getString(R.string.home_retry))
        retry.assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(10_000)
        retry.assertIsDisplayed().performClick()
        retry.assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, attempts) }
    }
}
