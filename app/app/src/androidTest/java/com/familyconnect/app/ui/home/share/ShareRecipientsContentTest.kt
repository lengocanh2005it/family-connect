package com.familyconnect.app.ui.home.share

import com.familyconnect.app.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.ui.common.model.UiText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShareRecipientsContentTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val members = listOf(ShareMember("a", "Mom"), ShareMember("b", "Dad"), ShareMember("c", "Emily"))
    private val expiresAt: Instant = Instant.now().plus(42, ChronoUnit.MINUTES)

    private fun editing(initial: Set<String>, selected: Set<String> = initial) =
        ShareRecipientsUiState.Editing(members, initialIds = initial, selectedIds = selected, expiresAt = expiresAt)

    private var saves = 0
    private var stops = 0

    private fun show(start: ShareRecipientsUiState.Editing) {
        var state by mutableStateOf(start)
        compose.setContent {
            ShareRecipientsContent(
                state = state,
                onBack = {},
                onToggleMember = { id -> state = state.copy(selectedIds = if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id, everyone = false) },
                onToggleEveryone = {
                    state = state.copy(
                        selectedIds = if (state.everyone) emptySet() else members.mapTo(mutableSetOf()) { it.id },
                        everyone = !state.everyone,
                    )
                },
                onRetry = {},
                onSave = { saves++ },
                onStop = { stops++ },
            )
        }
    }

    private fun memberRow(name: String) = compose.onNode(isToggleable() and hasText(name))
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    @Test fun showsTheLiveShareAndTheCurrentRecipients() {
        show(editing(setOf("a", "b")))
        compose.onNodeWithText(text(R.string.share_who_can_see)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.share_location_unknown_audience)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.share_selected_count, 2, 3)).assertIsDisplayed()
        memberRow("Mom").assertIsOn()
        memberRow("Dad").assertIsOn()
        memberRow("Emily").assertIsOff()
        compose.onNodeWithText(text(R.string.recipients_no_changes)).assertIsNotEnabled()
    }

    @Test fun removingSomeoneWarnsTheyWillLoseAccessAndEnablesSave() {
        show(editing(setOf("a", "b")))
        memberRow("Dad").performClick()
        compose.onNodeWithText(text(R.string.share_will_lose_access)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.recipients_removed_apply)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.recipients_save_changes)).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }

    @Test fun reTickingRemovesTheWarningAndDisablesSave() {
        show(editing(setOf("a", "b")))
        memberRow("Dad").performClick()
        memberRow("Dad").performClick()
        compose.onNodeWithText(text(R.string.share_will_lose_access)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.recipients_no_changes)).assertIsNotEnabled()
    }

    @Test fun addingSomeoneNeedsNoWarning() {
        show(editing(setOf("a")))
        memberRow("Emily").performClick()
        compose.onNodeWithText(text(R.string.share_will_lose_access)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.recipients_save_changes)).assertIsEnabled()
    }

    @Test fun explicitAllRecipientsDoNotDisplayFamilyVisibility() {
        show(editing(setOf("a", "b", "c")).copy(everyone = false, initialEveryone = false))
        val everyone = compose.onNode(isToggleable() and hasText(text(R.string.share_everyone)))
        everyone.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
        compose.onNodeWithText(text(R.string.recipients_no_changes)).assertIsNotEnabled()
        everyone.performClick().assertIsOn()
        compose.onNodeWithText(text(R.string.recipients_save_changes)).assertIsEnabled()
    }

    @Test fun selectingAllMembersIndividuallyDoesNotSelectEveryone() {
        show(editing(setOf("a", "b")))
        memberRow("Emily").performClick().assertIsOn()
        compose.onNode(isToggleable() and hasText(text(R.string.share_everyone)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
    }

    @Test fun clearingEveryoneCannotBeSaved() {
        show(editing(setOf("a", "b", "c")))
        compose.onNode(isToggleable() and hasText(text(R.string.share_everyone))).performClick()
        compose.onNodeWithText(text(R.string.share_choose_who)).assertIsNotEnabled()
    }

    @Test fun savingShowsProgressAndLocksTheButton() {
        show(editing(setOf("a"), setOf("a", "b")).copy(isSaving = true))
        compose.onNodeWithText(text(R.string.recipients_saving)).assertIsNotEnabled()
    }

    @Test fun errorIsShownAboveTheButton() {
        show(editing(setOf("a"), setOf("a", "b")).copy(error = UiText(R.string.error_network)))
        compose.onNodeWithText(text(R.string.error_network)).assertIsDisplayed()
    }

    @Test fun stopSharingIsReachable() {
        show(editing(setOf("a")))
        compose.onNodeWithTag("stop-sharing").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun sharingNowPillDescribesTheAudienceAndOpensTheEditor() {
        var clicks = 0
        compose.setContent {
            SharingNowPill(
                audience = SharingAudience(everyone = false, names = listOf("Mom", "Dad"), recipientCount = 2),
                expiresAt = expiresAt,
                onClick = { clicks++ },
            )
        }
        compose.onNodeWithText(text(R.string.share_two_named_people_can_see_you, "Mom", "Dad")).assertIsDisplayed()
        val audience = text(R.string.share_two_named_people_can_see_you, "Mom", "Dad")
        val locale = context.resources.configuration.locales[0]
        val until = expiresAt.atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", locale))
        val hint = text(R.string.share_pill_foreground_hint)
        val description = text(R.string.share_now_accessibility, audience, until, hint)
        compose.onNodeWithContentDescription(description).performClick()
        compose.runOnIdle { assertTrue(clicks == 1) }
    }

    @Test fun sharingNowPillForTheWholeFamily() {
        compose.setContent {
            SharingNowPill(
                audience = SharingAudience(everyone = true, names = emptyList(), recipientCount = 0),
                expiresAt = expiresAt,
                onClick = {},
            )
        }
        compose.onNodeWithText(text(R.string.share_location_family_audience)).assertIsDisplayed()
    }
}
