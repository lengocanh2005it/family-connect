package com.familyconnect.app.ui.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.formatting.rememberTickingNow
import com.familyconnect.app.ui.status.QuickStatusPill

@Composable
internal fun FamilyDirectoryScreen(
    vm: FamilyDirectoryViewModel,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onFamily: (String) -> Unit,
    onJoin: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    DirectoryLayout(
        stringResource(R.string.family_directory_title),
        vm,
        state,
        onBack,
        UiText(R.string.family_directory_load_failed),
    ) {
        val families = (state.content as? FamilyDirectoryState.Families)?.families
        if (families != null) {
            if (families.isEmpty()) {
                item { AppButton(stringResource(R.string.family_directory_create), onCreate, Modifier.fillMaxWidth()) }
                item { AppButton(stringResource(R.string.family_directory_join), onJoin, Modifier.fillMaxWidth()) }
                item { Text(stringResource(R.string.family_directory_empty)) }
            }
            items(families, key = { it.id }) { family ->
                AppActionCard(onClick = { onFamily(family.id) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(family.name) },
                        supportingContent = { Text(stringResource(family.role.labelResId())) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun FamilyMembersScreen(
    vm: FamilyDirectoryViewModel,
    onBack: () -> Unit,
    onInvite: (String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val current = state.content as? FamilyDirectoryState.Members
    val now = rememberTickingNow()
    DirectoryLayout(
        current?.family?.name ?: stringResource(R.string.family_members_title),
        vm,
        state,
        onBack,
        UiText(R.string.family_members_load_failed),
    ) {
        if (state == FamilyDirectoryState.Unavailable) {
            item {
                Text(stringResource(R.string.family_members_unavailable))
                AppButton(stringResource(R.string.family_back_to_directory), onBack, Modifier.padding(top = 8.dp))
            }
        } else if (current != null) {
            if (current.family.role == FamilyRole.OWNER) {
                item { AppButton(stringResource(R.string.family_invite_action), { onInvite(current.family.id) }) }
            }
            item { AppButton(stringResource(R.string.family_refresh), onClick = { vm.load() }) }
            item {
                FamilyMembersActions(
                    current,
                    onLeave = { vm.leave() },
                    onTransferLeave = vm::leave,
                    onDissolve = vm::dissolve,
                    onRemove = vm::removeMember,
                    onRetry = vm::retryPending,
                )
            }
            if (current.members.isEmpty()) item { Text(stringResource(R.string.family_members_empty)) }
            items(current.members, key = { it.userId }) { member ->
                ListItem(
                    headlineContent = { Text(member.displayName) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(member.role.labelResId()))
                            QuickStatusPill(member.quickStatus, now = now, ownerName = member.displayName)
                        }
                    },
                )
            }
        }
    }
}

private data class FamilyConfirmSpec(
    val title: UiText,
    val text: UiText,
    val confirmText: UiText,
    val onConfirm: () -> Unit,
)

@Composable
internal fun FamilyMembersActions(
    current: FamilyDirectoryState.Members,
    onLeave: () -> Unit,
    onTransferLeave: (String) -> Unit,
    onDissolve: () -> Unit,
    onRemove: (String) -> Unit,
    onRetry: () -> Unit,
) {
    var confirmation by remember { mutableStateOf<FamilyConfirmSpec?>(null) }
    Column(Modifier.fillMaxWidth()) {
        current.pending?.let { pending ->
            Text(UiText(R.string.family_pending_unconfirmed_notice, pending.label).resolve())
            AppButton(stringResource(R.string.family_retry), onRetry, Modifier.padding(top = 8.dp), enabled = !current.busy)
        }
        current.message?.let { message ->
            Text(message.resolve(), Modifier.padding(top = 8.dp))
        }
        when (current.family.role) {
            FamilyRole.MEMBER -> AppButton(
                stringResource(R.string.family_leave_action),
                {
                    confirmation = FamilyConfirmSpec(
                        UiText(R.string.family_leave_title),
                        UiText(R.string.family_leave_description),
                        UiText(R.string.family_leave_confirm),
                        onLeave,
                    )
                },
                Modifier.fillMaxWidth().padding(top = 8.dp),
                enabled = !current.busy && current.pending == null,
                style = AppButtonStyle.Destructive,
            )
            FamilyRole.OWNER -> {
                current.members.filter { it.role == FamilyRole.MEMBER }.forEach { member ->
                    AppButton(
                        stringResource(R.string.family_transfer_action, member.displayName),
                        {
                            confirmation = FamilyConfirmSpec(
                                UiText(R.string.family_transfer_title),
                                UiText(R.string.family_transfer_description, member.displayName),
                                UiText(R.string.family_transfer_confirm),
                                { onTransferLeave(member.userId) },
                            )
                        },
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        enabled = !current.busy && current.pending == null,
                    )
                    AppButton(
                        stringResource(R.string.family_remove_member_action, member.displayName),
                        {
                            confirmation = FamilyConfirmSpec(
                                UiText(R.string.family_remove_member_title),
                                UiText(R.string.family_remove_member_description, member.displayName),
                                UiText(R.string.family_remove_member_confirm),
                                { onRemove(member.userId) },
                            )
                        },
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        enabled = !current.busy && current.pending == null,
                        style = AppButtonStyle.Destructive,
                    )
                }
                AppButton(
                    stringResource(R.string.family_dissolve_action),
                    {
                        confirmation = FamilyConfirmSpec(
                            UiText(R.string.family_dissolve_title),
                            UiText(R.string.family_dissolve_description),
                            UiText(R.string.family_dissolve_confirm),
                            onDissolve,
                        )
                    },
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    enabled = !current.busy && current.pending == null,
                    style = AppButtonStyle.Destructive,
                )
            }
        }
    }
    confirmation?.let { spec ->
        AppConfirmationDialog(
            title = spec.title.resolve(),
            text = spec.text.resolve(),
            confirmText = spec.confirmText.resolve(),
            onConfirm = {
                confirmation = null
                spec.onConfirm()
            },
            onDismissRequest = { confirmation = null },
            destructive = true,
        )
    }
}

@Composable
private fun DirectoryLayout(
    title: String,
    vm: FamilyDirectoryViewModel,
    state: FamilyDirectoryState,
    onBack: () -> Unit,
    failureMessage: UiText,
    content: LazyListScope.() -> Unit,
) {
    val toast = rememberAppToastState()
    val resolvedFailureMessage = failureMessage.resolve()
    val retryText = stringResource(R.string.family_retry)
    LifecycleResumeEffect(vm) {
        vm.load(refresh = false)
        onPauseOrDispose {}
    }
    LaunchedEffect(state, resolvedFailureMessage, retryText) {
        toast.dismiss()
        if (state is FamilyDirectoryState.Error) {
            toast.show(
                resolvedFailureMessage,
                type = AppToastType.Error,
                duration = AppToastDuration.Indefinite,
                action = AppToastAction(retryText) { vm.load() },
            )
        }
    }
    AppToastContainer(state = toast) {
        AppScreenLayout(title, onBack, content = content)
        AppLoadingOverlay(isLoading = state is FamilyDirectoryState.Loading)
    }
}

@StringRes
private fun FamilyRole.labelResId(): Int = when (this) {
        FamilyRole.OWNER -> R.string.family_role_owner
        FamilyRole.MEMBER -> R.string.family_role_member
    }
