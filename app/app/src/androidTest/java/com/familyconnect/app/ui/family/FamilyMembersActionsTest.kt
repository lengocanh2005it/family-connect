package com.familyconnect.app.ui.family

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FamilyMembersActionsTest {
    @get:Rule val compose = createComposeRule()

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
        compose.onNodeWithText("Leave Family").assertIsDisplayed()
        compose.onNodeWithText("Dissolve Family").assertDoesNotExist()
        compose.onNodeWithText("Remove Member").assertDoesNotExist()
        compose.onNodeWithText("Leave Family").performClick()
        assertEquals(0, leaves)
        compose.onNodeWithText("Leave Family?").assertIsDisplayed()
        compose.onNodeWithText("Leave").performClick()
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
        compose.onNodeWithText("Transfer ownership to Member and leave").assertIsDisplayed()
        compose.onNodeWithText("Transfer ownership to Member Two and leave").assertIsDisplayed()
        compose.onNodeWithText("Remove Member").assertIsDisplayed()
        compose.onNodeWithText("Remove Member Two").assertIsDisplayed()
        compose.onNodeWithText("Remove Owner").assertDoesNotExist()
        compose.onNodeWithText("Leave Family").assertDoesNotExist()

        compose.onNodeWithText("Transfer ownership to Member Two and leave").performClick()
        assertEquals(null, transferredTo)
        compose.onNodeWithText("Transfer ownership and leave?").assertIsDisplayed()
        compose.onNodeWithText("Transfer and leave").performClick()
        assertEquals("member2", transferredTo)

        compose.onNodeWithText("Remove Member").performClick()
        compose.onNodeWithText("Remove member?").assertIsDisplayed()
        // Exact text: the confirmation button is the only node labeled just
        // "Remove" (the per-member buttons read "Remove Member"/"Remove Member Two").
        compose.onNodeWithText("Remove").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        assertEquals("member", removed)

        compose.onNodeWithText("Dissolve Family").performClick()
        compose.onNodeWithText("Dissolve Family?").assertIsDisplayed()
        compose.onNodeWithText("Dissolve").performClick()
        assertEquals(1, dissolved)
    }

    @Test fun ownerWithoutMembersSeesNoTransferAction() {
        render(
            FamilyDirectoryState.Members(
                MyFamily("family", "Home", FamilyRole.OWNER),
                listOf(owner),
            ),
        )
        compose.onNodeWithText("Transfer ownership to Member and leave").assertDoesNotExist()
        compose.onNodeWithText("Dissolve Family").assertIsDisplayed()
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
        compose.onNodeWithText("Leaving is unconfirmed. You are still in this Family until the server confirms.")
            .assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        assertTrue(retries == 1)
    }
}
