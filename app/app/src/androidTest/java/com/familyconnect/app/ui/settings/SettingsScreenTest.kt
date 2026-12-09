package com.familyconnect.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.profile.OwnProfileDto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rendersPrivacyActionsAndRequiresDeletionConfirmation() {
        var deletions = 0
        compose.setContent {
            MaterialTheme {
                SettingsContent(
                    SettingsUiState.Content(profile = OwnProfileDto("profile", displayName = "Synthetic Profile"),
                        families = listOf(MyFamily("family", "Family", FamilyRole.OWNER)), familiesVerified = true, pendingRevoke = true),
                    onBack = {}, onRefresh = {}, onName = {}, onStopAll = {}, onDeletion = { deletions++ }, onSignOut = {}, onFamilies = {},
                )
            }
        }
        fun show(text: String) {
            compose.onNodeWithTag("page-list").performScrollToNode(hasText(text))
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        show("Save display name")
        show("Refresh privacy")
        show("Retry Stop All Sharing")
        show("Family management")
        show("Request manual data deletion")
        compose.onNodeWithText("Request manual data deletion").performClick()
        assertEquals(0, deletions)
        compose.onNodeWithText("Request manual deletion?").assertIsDisplayed()
        compose.onNodeWithText("Confirm").performClick()
        assertEquals(1, deletions)
        show("Stop All Sharing and Sign Out")
        show("Sign Out Only")
    }
}
