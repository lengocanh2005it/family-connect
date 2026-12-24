package com.familyconnect.app.ui.help

import android.content.Context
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
import androidx.test.core.app.ApplicationProvider
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.help.HelpDelivery
import com.familyconnect.app.core.help.HelpRequest
import com.familyconnect.app.ui.common.formatting.accuracyLabel
import com.familyconnect.app.ui.common.formatting.capturedLabel
import com.familyconnect.app.ui.common.formatting.coordinatesLabel
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HelpScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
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
        show(context.getString(R.string.help_disclaimer))
        compose.onNodeWithText(context.getString(R.string.help_confirm_send)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.help_review_request)).performClick()
        assertEquals(0, sends)
        val body = context.getString(
            R.string.help_confirmation_body,
            "Synthetic Family",
            "Please call me",
            context.getString(R.string.help_no_location_attached),
            context.getString(R.string.help_disclaimer),
        )
        compose.onNodeWithText(body).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        assertEquals(0, sends)
        compose.onNodeWithText(context.getString(R.string.help_confirm_send)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.help_review_request)).performClick()
        compose.onNodeWithText(context.getString(R.string.help_confirm_send)).performClick()
        assertEquals(1, sends)
    }

    @Test fun confirmationPreviewsTheExactOptionalSnapshot() {
        val location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")
        render(ready.copy(location = location))
        compose.onNodeWithText(context.getString(R.string.help_review_request)).performClick()
        compose.onNodeWithText(context.getString(R.string.help_no_location_attached)).assertDoesNotExist()
        val description = context.getString(
            R.string.help_location_description,
            location.coordinatesLabel(),
            location.accuracyLabel().resolve(context),
            location.capturedLabel(context.resources.configuration.locales[0]).resolve(context),
        )
        val body = context.getString(
            R.string.help_confirmation_body,
            "Synthetic Family",
            "Please call me",
            description,
            context.getString(R.string.help_disclaimer),
        )
        compose.onNode(hasText(body) and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
    }

    @Test fun failedRequestCanRetryEvenWithAnEmptyComposer() {
        var retried: String? = null
        val request = HelpRequest("same-id", "Original request", null, HelpDelivery.FAILED)
        render(ready.copy(text = "", requests = listOf(request)), onRetry = { retried = it })
        compose.onNodeWithText(context.getString(R.string.help_review_request)).assertIsNotEnabled()
        show(context.getString(R.string.help_retry_request))
        compose.onNodeWithText(context.getString(R.string.help_retry_request)).performClick()
        assertEquals("same-id", retried)
    }

    @Test fun locationFailureOffersRetryAndSendWithoutLocation() {
        var removed = 0
        render(ready.copy(locationError = UiText(R.string.help_location_unavailable)), onRemove = { removed++ })
        show(context.getString(R.string.help_location_unavailable))
        show(context.getString(R.string.help_retry_location))
        show(context.getString(R.string.help_send_without_location))
        compose.onNodeWithText(context.getString(R.string.help_send_without_location)).performClick()
        assertEquals(1, removed)
    }

    @Test fun missingFamilyOffersFamilyManagement() {
        var opens = 0
        render(HelpUiState.NoFamily, onFamilies = { opens++ })
        show(context.getString(R.string.help_family_management))
        compose.onNodeWithText(context.getString(R.string.help_family_management)).performClick()
        assertEquals(1, opens)
    }

    @Test fun locationSwitchRequestsASnapshot() {
        var requested = 0
        render(onLocation = { requested++ })
        show(context.getString(R.string.help_attach_current_location))
        compose.onNode(isToggleable()).assertIsOff().performClick()
        assertEquals(1, requested)
    }

    @Test fun attachedLocationCanBeSwitchedOff() {
        var removed = 0
        render(ready.copy(location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")), onRemove = { removed++ })
        show(context.getString(R.string.help_location_attached))
        compose.onNode(isToggleable()).assertIsOn().performClick()
        assertEquals(1, removed)
    }

    @Test fun unconfirmedRequestTurnsTheMainActionIntoRetry() {
        var retried: String? = null
        val request = HelpRequest("same-id", "Original request", null, HelpDelivery.FAILED)
        render(ready.copy(retryRequest = request), onRetry = { retried = it })
        compose.onNodeWithText(context.getString(R.string.help_review_request)).assertDoesNotExist()
        show(context.getString(R.string.help_not_confirmed))
        compose.onNodeWithText(context.getString(R.string.help_retry_request)).performClick()
        assertEquals("same-id", retried)
    }

    @Test fun knownPlaceNameReplacesTheCoordinatesOnScreenAndInTheConfirmation() {
        val place = "Nguyen Hue, Ben Nghe, District 1"
        val location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")
        render(ready.copy(location = location), placeName = place)
        show(place)
        compose.onNodeWithText(context.getString(R.string.help_review_request)).performClick()
        val description = context.getString(
            R.string.help_location_description,
            place,
            location.accuracyLabel().resolve(context),
            location.capturedLabel(context.resources.configuration.locales[0]).resolve(context),
        )
        val body = context.getString(
            R.string.help_confirmation_body,
            "Synthetic Family",
            "Please call me",
            description,
            context.getString(R.string.help_disclaimer),
        )
        compose.onNode(hasText(body) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithText(location.coordinatesLabel(), substring = true).assertDoesNotExist()
    }
}
