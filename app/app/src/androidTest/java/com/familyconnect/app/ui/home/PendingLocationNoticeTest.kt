package com.familyconnect.app.ui.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PendingLocationNoticeTest {
    @get:Rule val compose = createComposeRule()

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
        val retry = compose.onNodeWithText("Retry")
        retry.assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(10_000)
        retry.assertIsDisplayed().performClick()
        retry.assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, attempts) }
    }
}
