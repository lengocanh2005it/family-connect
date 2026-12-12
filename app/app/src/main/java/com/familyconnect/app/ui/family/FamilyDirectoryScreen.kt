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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    DirectoryLayout("Families", vm, state, onBack, "Couldn’t load your Families.") {
        val families = (state.content as? FamilyDirectoryState.Families)?.families
        if (families != null) {
            if (families.isEmpty()) {
                item { AppButton("Create Family", onCreate, Modifier.fillMaxWidth()) }
                item { AppButton("Join family", onJoin, Modifier.fillMaxWidth()) }
                item { Text("You don’t belong to a Family yet.") }
            }
            items(families, key = { it.id }) { family ->
                AppActionCard(onClick = { onFamily(family.id) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(family.name) },
                        supportingContent = { Text(family.role.label) },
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
    DirectoryLayout(current?.family?.name ?: "Family members", vm, state, onBack, "Couldn’t load Family members.") {
        if (state == FamilyDirectoryState.Unavailable) {
            item {
                Text("This Family is no longer available.")
                AppButton("Back to Families", onBack, Modifier.padding(top = 8.dp))
            }
        } else if (current != null) {
            if (current.family.role == FamilyRole.OWNER) {
                item { AppButton("Invite to Family", { onInvite(current.family.id) }) }
            }
            item { AppButton("Refresh", onClick = { vm.load() }) }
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
            if (current.members.isEmpty()) item { Text("No Family members to show.") }
            items(current.members, key = { it.userId }) { member ->
                ListItem(
                    headlineContent = { Text(member.displayName) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(member.role.label)
                            QuickStatusPill(member.quickStatus, now = now, ownerName = member.displayName)
                        }
                    },
                )
            }
        }
    }
}

private data class FamilyConfirmSpec(
    val title: String,
    val text: String,
    val confirmText: String,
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
            Text("${pending.label} is unconfirmed. You are still in this Family until the server confirms.")
            AppButton("Retry", onRetry, Modifier.padding(top = 8.dp), enabled = !current.busy)
        }
        current.message?.let { message ->
            Text(message, Modifier.padding(top = 8.dp))
        }
        when (current.family.role) {
            FamilyRole.MEMBER -> AppButton(
                "Leave Family",
                {
                    confirmation = FamilyConfirmSpec(
                        "Leave Family?",
                        "You will lose access to this Family. Your membership becomes inactive.",
                        "Leave",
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
                        "Transfer ownership to ${member.displayName} and leave",
                        {
                            confirmation = FamilyConfirmSpec(
                                "Transfer ownership and leave?",
                                "${member.displayName} becomes the Family Owner and you leave the Family.",
                                "Transfer and leave",
                                { onTransferLeave(member.userId) },
                            )
                        },
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        enabled = !current.busy && current.pending == null,
                    )
                    AppButton(
                        "Remove ${member.displayName}",
                        {
                            confirmation = FamilyConfirmSpec(
                                "Remove member?",
                                "${member.displayName} loses access to this Family immediately.",
                                "Remove",
                                { onRemove(member.userId) },
                            )
                        },
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        enabled = !current.busy && current.pending == null,
                        style = AppButtonStyle.Destructive,
                    )
                }
                AppButton(
                    "Dissolve Family",
                    {
                        confirmation = FamilyConfirmSpec(
                            "Dissolve Family?",
                            "This Family and its active data will be closed for everyone.",
                            "Dissolve",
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
            title = spec.title,
            text = spec.text,
            confirmText = spec.confirmText,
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
    failureMessage: String,
    content: LazyListScope.() -> Unit,
) {
    val toast = rememberAppToastState()
    LifecycleResumeEffect(vm) {
        vm.load(refresh = false)
        onPauseOrDispose {}
    }
    LaunchedEffect(state) {
        toast.dismiss()
        if (state is FamilyDirectoryState.Error) {
            toast.show(
                failureMessage,
                type = AppToastType.Error,
                duration = AppToastDuration.Indefinite,
                action = AppToastAction("Retry") { vm.load() },
            )
        }
    }
    AppToastContainer(state = toast) {
        AppScreenLayout(title, onBack, content = content)
        AppLoadingOverlay(isLoading = state is FamilyDirectoryState.Loading)
    }
}

private val FamilyRole.label: String
    get() = when (this) {
        FamilyRole.OWNER -> "Owner"
        FamilyRole.MEMBER -> "Member"
    }
