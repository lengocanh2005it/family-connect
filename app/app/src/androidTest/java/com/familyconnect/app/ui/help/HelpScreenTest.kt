package com.familyconnect.app.ui.help

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.help.HelpDelivery
import com.familyconnect.app.core.help.HelpRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HelpScreenTest {
    @get:Rule val compose = createComposeRule()
    private val ready = HelpUiState.Ready(MyFamily("family", "Synthetic Family", FamilyRole.MEMBER), text = "Please call me")

    private fun show(text: String) {
        compose.onNodeWithTag("page-list").performScrollToNode(hasText(text))
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun render(
        initial: HelpUiState = ready,
        onConfirm: () -> Unit = {},
        onRetry: (String) -> Unit = {},
        onRemove: () -> Unit = {},
        onLocation: () -> Unit = {},
        placeName: String? = null,
        onFamilies: () -> Unit = {},
    ) {
        val state = mutableStateOf(initial)
        compose.setContent {
            MaterialTheme {
                HelpContent(state.value, {}, {}, onFamilies, {}, onLocation, onRemove,
                    onReview = { state.value = (state.value as HelpUiState.Ready).copy(confirming = true) },
                    onCancel = { state.value = (state.value as HelpUiState.Ready).copy(confirming = false) },
                    onConfirm = onConfirm, onRetry = onRetry, onChat = {}, placeName = { placeName })
            }
        }
    }

    @Test fun reviewShowsMessageRecipientAndDisclaimerAndCancelDoesNotSend() {
        var sends = 0
        render(onConfirm = { sends++ })
        show(HELP_DISCLAIMER)
        compose.onNodeWithText("Confirm and send").assertDoesNotExist()
        compose.onNodeWithText("Review help request").performClick()
        assertEquals(0, sends)
        compose.onNodeWithText("To active members of Synthetic Family", substring = true).assertIsDisplayed()
        compose.onNodeWithText("No location attached.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, sends)
        compose.onNodeWithText("Confirm and send").assertDoesNotExist()
        compose.onNodeWithText("Review help request").performClick()
        compose.onNodeWithText("Confirm and send").performClick()
        assertEquals(1, sends)
    }

    @Test fun confirmationPreviewsTheExactOptionalSnapshot() {
        render(ready.copy(location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")))
        compose.onNodeWithText("Review help request").performClick()
        compose.onNodeWithText("No location attached.").assertDoesNotExist()
        compose.onNode(hasText("Location: 10.50000, 106.50000 · ±12 m", substring = true) and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
    }

    @Test fun failedRequestCanRetryEvenWithAnEmptyComposer() {
        var retried: String? = null
        val request = HelpRequest("same-id", "Original request", null, HelpDelivery.FAILED)
        render(ready.copy(text = "", requests = listOf(request)), onRetry = { retried = it })
        compose.onNodeWithText("Review help request").assertIsNotEnabled()
        show("Retry help request")
        compose.onNodeWithText("Retry help request").performClick()
        assertEquals("same-id", retried)
    }

    @Test fun locationFailureOffersRetryAndSendWithoutLocation() {
        var removed = 0
        render(ready.copy(locationError = "No current GPS fix"), onRemove = { removed++ })
        show("No current GPS fix")
        show("Retry location")
        show("Send without location")
        compose.onNodeWithText("Send without location").performClick()
        assertEquals(1, removed)
    }

    @Test fun missingFamilyOffersFamilyManagement() {
        var opens = 0
        render(HelpUiState.NoFamily, onFamilies = { opens++ })
        show("Family management")
        compose.onNodeWithText("Family management").performClick()
        assertEquals(1, opens)
    }

    @Test fun locationSwitchRequestsASnapshot() {
        var requested = 0
        render(onLocation = { requested++ })
        show("Attach current location")
        compose.onNode(isToggleable()).assertIsOff().performClick()
        assertEquals(1, requested)
    }

    @Test fun attachedLocationCanBeSwitchedOff() {
        var removed = 0
        render(ready.copy(location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")), onRemove = { removed++ })
        show("Location attached")
        compose.onNode(isToggleable()).assertIsOn().performClick()
        assertEquals(1, removed)
    }

    @Test fun unconfirmedRequestTurnsTheMainActionIntoRetry() {
        var retried: String? = null
        val request = HelpRequest("same-id", "Original request", null, HelpDelivery.FAILED)
        render(ready.copy(retryRequest = request), onRetry = { retried = it })
        compose.onNodeWithText("Review help request").assertDoesNotExist()
        show("Not confirmed")
        compose.onNodeWithText("Retry help request").performClick()
        assertEquals("same-id", retried)
    }

    @Test fun knownPlaceNameReplacesTheCoordinatesOnScreenAndInTheConfirmation() {
        val place = "Nguyen Hue, Ben Nghe, District 1"
        val location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")
        render(ready.copy(location = location), placeName = place)
        show(place)
        compose.onNodeWithText("Review help request").performClick()
        compose.onNode(hasText("Location: $place · ±12 m", substring = true) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithText("10.50000", substring = true).assertDoesNotExist()
    }
}
