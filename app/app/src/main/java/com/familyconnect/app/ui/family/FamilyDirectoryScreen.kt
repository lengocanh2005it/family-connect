package com.familyconnect.app.ui.family

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType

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
            if (current.members.isEmpty()) item { Text("No Family members to show.") }
            items(current.members, key = { it.userId }) { member ->
                ListItem(
                    headlineContent = { Text(member.displayName) },
                    supportingContent = { Text(member.role.label) },
                )
            }
        }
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
