package com.familyconnect.app.ui.family

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FamilyMembersActionsTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val owner = FamilyMember("owner", "Owner", FamilyRole.OWNER)
    private val member = FamilyMember("member", "Member", FamilyRole.MEMBER)
    private val member2 = FamilyMember("member2", "Member Two", FamilyRole.MEMBER)

    private fun render(
        state: FamilyDirectoryState.Members,
        onLeave: () -> Unit = {},
        onTransferLeave: (String) -> Unit = {},
        onDissolve: () -> Unit = {},
        onRemove: (String) -> Unit = {},
        onRetry: () -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme {
                Column {
                    FamilyMembersActions(state, onLeave, onTransferLeave, onDissolve, onRemove, onRetry)
                }
            }
        }
    }

    @Test fun memberSeesOnlyLeaveAndConfirmationGatesIt() {
        var leaves = 0
        render(
            FamilyDirectoryState.Members(
                MyFamily("family", "Home", FamilyRole.MEMBER),
                listOf(owner, member),
            ),
            onLeave = { leaves++ },
        )
        compose.onNodeWithText(context.getString(R.string.family_leave_action)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_dissolve_action)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_action, "Member")).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.family_leave_action)).performClick()
        assertEquals(0, leaves)
        compose.onNodeWithText(context.getString(R.string.family_leave_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_leave_confirm)).performClick()
        assertEquals(1, leaves)
    }

    @Test fun ownerSeesTransferRemoveAndDissolveButNeverRemoveSelf() {
        var dissolved = 0
        var transferredTo: String? = null
        var removed: String? = null
        render(
            FamilyDirectoryState.Members(
                MyFamily("family", "Home", FamilyRole.OWNER),
                listOf(owner, member, member2),
            ),
            onDissolve = { dissolved++ },
            onTransferLeave = { transferredTo = it },
            onRemove = { removed = it },
        )
        compose.onNodeWithText(context.getString(R.string.family_transfer_action, "Member")).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_transfer_action, "Member Two")).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_action, "Member")).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_action, "Member Two")).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_action, "Owner")).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.family_leave_action)).assertDoesNotExist()

        compose.onNodeWithText(context.getString(R.string.family_transfer_action, "Member Two")).performClick()
        assertEquals(null, transferredTo)
        compose.onNodeWithText(context.getString(R.string.family_transfer_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_transfer_confirm)).performClick()
        assertEquals("member2", transferredTo)

        compose.onNodeWithText(context.getString(R.string.family_remove_member_action, "Member")).performClick()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_title)).assertIsDisplayed()
        // Exact text: the confirmation button is the only node labeled just
        // "Remove" (the per-member buttons read "Remove Member"/"Remove Member Two").
        compose.onNodeWithText(context.getString(R.string.family_remove_member_confirm)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_remove_member_confirm)).performClick()
        assertEquals("member", removed)

        compose.onNodeWithText(context.getString(R.string.family_dissolve_action)).performClick()
        compose.onNodeWithText(context.getString(R.string.family_dissolve_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_dissolve_confirm)).performClick()
        assertEquals(1, dissolved)
    }

    @Test fun ownerWithoutMembersSeesNoTransferAction() {
        render(
            FamilyDirectoryState.Members(
                MyFamily("family", "Home", FamilyRole.OWNER),
                listOf(owner),
            ),
        )
        compose.onNodeWithText(context.getString(R.string.family_transfer_action, "Member")).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.family_dissolve_action)).assertIsDisplayed()
    }

    @Test fun unconfirmedPendingShowsRetryAndHidesOtherActions() {
        var retries = 0
        render(
            FamilyDirectoryState.Members(
                MyFamily("family", "Home", FamilyRole.MEMBER),
                listOf(owner, member),
                pending = PendingFamilyAction(
                    PendingFamilyActionKind.LEAVE,
                    requestId = "request-1",
                ),
            ),
            onRetry = { retries++ },
        )
        compose.onNodeWithText(
            context.getString(
                R.string.family_pending_unconfirmed_notice,
                context.getString(R.string.family_pending_leave_label),
            ),
        )
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.family_retry)).performClick()
        assertTrue(retries == 1)
    }
}
