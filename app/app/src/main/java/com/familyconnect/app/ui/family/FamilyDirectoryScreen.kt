package com.familyconnect.app.ui.family

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Crown
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.UserMinus
import com.composables.icons.lucide.UserPlus
import com.composables.icons.lucide.Users
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppActionRow
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppEmptyState
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppRowDivider
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.formatting.rememberTickingNow
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import com.familyconnect.app.ui.status.QuickStatusPill
import java.time.Instant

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
                item {
                    AppEmptyState(
                        Lucide.Users,
                        stringResource(R.string.family_directory_empty),
                        stringResource(R.string.family_directory_empty_body),
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                        AppButton(stringResource(R.string.family_directory_create), onCreate, Modifier.fillMaxWidth(), size = AppButtonSize.Large)
                        AppButton(
                            stringResource(R.string.family_directory_join), onJoin, Modifier.fillMaxWidth(),
                            style = AppButtonStyle.Outlined, size = AppButtonSize.Large,
                        )
                    }
                }
            }
            items(families, key = { it.id }) { family ->
                AppActionCard(Lucide.Users, family.name, stringResource(family.role.labelResId())) { onFamily(family.id) }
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
        actions = {
            if (current != null) {
                AppIconButton(onClick = { vm.load() }) {
                    Icon(Lucide.RefreshCw, contentDescription = stringResource(R.string.family_refresh))
                }
            }
        },
    ) {
        if (state == FamilyDirectoryState.Unavailable) {
            item {
                AppEmptyState(
                    Lucide.Users,
                    stringResource(R.string.family_members_title),
                    stringResource(R.string.family_members_unavailable),
                    action = stringResource(R.string.family_back_to_directory),
                    onAction = onBack,
                )
            }
        } else if (current != null) {
            if (current.family.role == FamilyRole.OWNER) {
                item(key = "invite") {
                    AppButton(
                        stringResource(R.string.family_invite_action), { onInvite(current.family.id) }, Modifier.fillMaxWidth(),
                        size = AppButtonSize.Large,
                        leadingIcon = { Icon(Lucide.UserPlus, contentDescription = null, Modifier.size(20.dp)) },
                    )
                }
            }
            item(key = "members") {
                Column {
                    SectionLabel(stringResource(R.string.family_members_title), trailing = current.members.size.toString())
                    ShareCard(Modifier.animateContentSize()) {
                        if (current.members.isEmpty()) {
                            Text(stringResource(R.string.family_members_empty), Modifier.padding(AppSpacing.regular))
                        }
                        current.members.forEachIndexed { index, member ->
                            if (index > 0) AppRowDivider(MemberAvatarSize)
                            MemberRow(member, now)
                        }
                    }
                }
            }
            item(key = "manage") {
                Column {
                    SectionLabel(stringResource(R.string.settings_family_management))
                    FamilyMembersActions(
                        current,
                        onLeave = { vm.leave() },
                        onTransferLeave = vm::leave,
                        onDissolve = vm::dissolve,
                        onRemove = vm::removeMember,
                        onRetry = vm::retryPending,
                    )
                }
            }
        }
    }
}

private val MemberAvatarSize = 44.dp

@Composable
private fun MemberRow(member: FamilyMember, now: Instant) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppAvatar(member.displayName, Modifier.size(MemberAvatarSize).clearAndSetSemantics { }, member.userId)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(member.displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(member.role.labelResId()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            QuickStatusPill(member.quickStatus, now = now, ownerName = member.displayName)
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
    val enabled = !current.busy && current.pending == null
    ShareCard(Modifier.animateContentSize()) {
        current.pending?.let { pending ->
            Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                Text(UiText(R.string.family_pending_unconfirmed_notice, pending.label).resolve(), style = MaterialTheme.typography.bodyMedium)
                AppButton(stringResource(R.string.family_retry), onRetry, enabled = !current.busy)
            }
        }
        current.message?.let { message ->
            Text(message.resolve(), Modifier.padding(AppSpacing.regular), style = MaterialTheme.typography.bodyMedium)
        }
        when (current.family.role) {
            FamilyRole.MEMBER -> AppActionRow(Lucide.LogOut, stringResource(R.string.family_leave_action), enabled, destructive = true) {
                confirmation = FamilyConfirmSpec(
                    UiText(R.string.family_leave_title),
                    UiText(R.string.family_leave_description),
                    UiText(R.string.family_leave_confirm),
                    onLeave,
                )
            }
            FamilyRole.OWNER -> {
                current.members.filter { it.role == FamilyRole.MEMBER }.forEach { member ->
                    AppActionRow(Lucide.Crown, stringResource(R.string.family_transfer_action, member.displayName), enabled) {
                        confirmation = FamilyConfirmSpec(
                            UiText(R.string.family_transfer_title),
                            UiText(R.string.family_transfer_description, member.displayName),
                            UiText(R.string.family_transfer_confirm),
                            { onTransferLeave(member.userId) },
                        )
                    }
                    AppRowDivider()
                    AppActionRow(
                        Lucide.UserMinus, stringResource(R.string.family_remove_member_action, member.displayName), enabled, destructive = true,
                    ) {
                        confirmation = FamilyConfirmSpec(
                            UiText(R.string.family_remove_member_title),
                            UiText(R.string.family_remove_member_description, member.displayName),
                            UiText(R.string.family_remove_member_confirm),
                            { onRemove(member.userId) },
                        )
                    }
                    AppRowDivider()
                }
                AppActionRow(Lucide.Trash2, stringResource(R.string.family_dissolve_action), enabled, destructive = true) {
                    confirmation = FamilyConfirmSpec(
                        UiText(R.string.family_dissolve_title),
                        UiText(R.string.family_dissolve_description),
                        UiText(R.string.family_dissolve_confirm),
                        onDissolve,
                    )
                }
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
    actions: @Composable RowScope.() -> Unit = {},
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
        AppScreenLayout(title, onBack, actions = actions, content = content)
        AppLoadingOverlay(isLoading = state is FamilyDirectoryState.Loading)
    }
}

@StringRes
private fun FamilyRole.labelResId(): Int = when (this) {
        FamilyRole.OWNER -> R.string.family_role_owner
        FamilyRole.MEMBER -> R.string.family_role_member
    }
