package com.familyconnect.app.ui.family.members

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.ui.common.components.AppAlertDialog
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun FamilyMembersScreen(vm: FamilyMembersViewModel, onBack: () -> Unit, onLeft: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(state) {
        when (val current = state) {
            FamilyMembersUiState.Left -> onLeft()
            is FamilyMembersUiState.Content -> current.message?.let {
                toast.show(it)
                vm.messageShown()
            }
            else -> Unit
        }
    }
    AppScreenLayout("Family members", onBack) {
        when (val current = state) {
            FamilyMembersUiState.Loading, FamilyMembersUiState.Left -> item { CircularProgressIndicator() }
            is FamilyMembersUiState.Error -> item {
                Text(current.message, style = MaterialTheme.typography.bodyMedium)
                if (current.canRetry) {
                    AppButton("Try again", vm::retry, Modifier.padding(top = AppSpacing.medium), style = AppButtonStyle.Outlined)
                }
            }
            is FamilyMembersUiState.Content -> {
                items(current.members, key = { it.userId }) { member ->
                    MemberRow(
                        member = member,
                        isMe = member.userId == current.myUserId,
                        ownerActions = current.isOwner && member.userId != current.myUserId,
                        enabled = !current.busy,
                        onTransfer = { vm.requestTransfer(member.userId) },
                        onRemove = { vm.requestRemove(member.userId) },
                    )
                }
                item {
                    AppButton(
                        text = "Leave family",
                        onClick = vm::requestLeave,
                        modifier = Modifier.fillMaxWidth(),
                        style = AppButtonStyle.Destructive,
                        enabled = !current.busy,
                        isLoading = current.busy,
                    )
                }
            }
        }
    }
    (state as? FamilyMembersUiState.Content)?.dialog?.let { MembersDialogHost(it, vm::confirm, vm::dismissDialog) }
}

@Composable
private fun MemberRow(
    member: FamilyMemberDto,
    isMe: Boolean,
    ownerActions: Boolean,
    enabled: Boolean,
    onTransfer: () -> Unit,
    onRemove: () -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.medium)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppAvatar(member.displayName)
                Text(
                    if (isMe) "${member.displayName} (you)" else member.displayName,
                    Modifier.weight(1f).padding(start = 12.dp),
                )
                Text(
                    if (member.role == "OWNER") "Owner" else "Member",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (ownerActions) {
                Row(Modifier.padding(top = AppSpacing.medium), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("Make owner", onTransfer, style = AppButtonStyle.Outlined, size = AppButtonSize.Small, enabled = enabled)
                    AppButton("Remove", onRemove, style = AppButtonStyle.Text, size = AppButtonSize.Small, enabled = enabled)
                }
            }
        }
    }
}

@Composable
private fun MembersDialogHost(dialog: MembersDialog, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    when (dialog) {
        is MembersDialog.ConfirmLeave -> AppConfirmationDialog(
            title = "Leave this family?",
            text = if (dialog.dissolves) {
                "You are the only member. Leaving ends the family for good."
            } else {
                "You stop sharing your location with this family and leave its chats. You need a new invite to come back."
            },
            confirmText = "Leave",
            onConfirm = onConfirm,
            onDismissRequest = onDismiss,
            destructive = true,
        )
        MembersDialog.TransferRequired -> AppAlertDialog(
            title = "Choose a new owner first",
            text = "The owner can't leave while other members remain. Tap \"Make owner\" on another member, then leave.",
            onConfirm = onConfirm,
            onDismissRequest = onDismiss,
        )
        is MembersDialog.ConfirmRemove -> AppConfirmationDialog(
            title = "Remove ${dialog.member.displayName}?",
            text = "They stop seeing the family's locations and chats right away. They need a new invite to come back.",
            confirmText = "Remove",
            onConfirm = onConfirm,
            onDismissRequest = onDismiss,
            destructive = true,
        )
        is MembersDialog.ConfirmTransfer -> AppConfirmationDialog(
            title = "Make ${dialog.member.displayName} the owner?",
            text = "You become a member. Only the new owner can invite or remove people.",
            confirmText = "Make owner",
            onConfirm = onConfirm,
            onDismissRequest = onDismiss,
        )
    }
}
