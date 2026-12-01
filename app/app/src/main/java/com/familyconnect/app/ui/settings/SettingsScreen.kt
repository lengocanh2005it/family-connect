package com.familyconnect.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.dto.MyActiveShareDto
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class SettingsDialog { StopAll, Deletion }

@Composable
internal fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onContext: () -> Unit = {},
    onTemplate: (() -> Unit)? = null,
    onOpenFamily: (familyId: String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val signingOut by vm.signingOut.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    AppScreenLayout("Settings", onBack) {
        if (BuildConfig.DEBUG && onTemplate != null) {
            item { AppButton("State demo", onClick = onTemplate) }
        }
        when (val current = state) {
            SettingsUiState.Loading -> item { CircularProgressIndicator() }
            is SettingsUiState.Failed -> item {
                Text(current.message)
                AppButton("Try again", vm::load, modifier = Modifier.padding(top = AppSpacing.small))
            }
            is SettingsUiState.Ready -> {
                val c = current.content
                item { Card("Profile") { Profile(c, vm) } }
                item { Card("Who can see my location") { Sharing(c, onStopAll = { dialog = SettingsDialog.StopAll }) } }
                item {
                    Card("Families") {
                        if (c.families.isEmpty()) Text("You are not in a family yet.")
                        c.families.forEach { family ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(family.name)
                                    Text(if (family.role == "OWNER") "Owner" else "Member", style = MaterialTheme.typography.bodySmall)
                                }
                                AppButton("Members and leave", { onOpenFamily(family.id) }, style = AppButtonStyle.Secondary, size = AppButtonSize.Small)
                            }
                        }
                    }
                }
                item { Card("Your data") { Deletion(c.deletion, onRequest = { dialog = SettingsDialog.Deletion }) } }
            }
        }
        item { AppButton("Context", onClick = onContext, style = AppButtonStyle.Secondary) }
        item {
            AppButton("Sign out", onClick = vm::signOut, style = AppButtonStyle.Destructive, isLoading = signingOut)
        }
    }
    when (dialog) {
        SettingsDialog.StopAll -> AppConfirmationDialog(
            title = "Stop all sharing?",
            // F22: never promise to withdraw what others already saw.
            text = "Your family stops getting new locations from you. Locations they already saw or saved can't be taken back.",
            confirmText = "Stop sharing",
            onConfirm = vm::stopAllSharing,
            onDismissRequest = { dialog = null },
            destructive = true,
        )
        SettingsDialog.Deletion -> AppConfirmationDialog(
            title = "Request data deletion?",
            text = "We save your request and process it by hand. Nothing is deleted right away, and data others already saw can't be taken back.",
            confirmText = "Send request",
            onConfirm = vm::requestDeletion,
            onDismissRequest = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun Profile(c: SettingsContent, vm: SettingsViewModel) {
    val edit = c.nameEdit
    if (edit == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.displayName, style = MaterialTheme.typography.titleMedium)
                Text(c.email, style = MaterialTheme.typography.bodySmall)
            }
            AppButton("Edit name", vm::startEditingName, style = AppButtonStyle.Secondary, size = AppButtonSize.Small)
        }
    } else {
        AppTextField(edit.draft, vm::updateNameDraft, "Your name", Modifier.fillMaxWidth(), error = edit.error, enabled = !edit.saving)
        Row(Modifier.padding(top = AppSpacing.small), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            AppButton("Save", vm::saveName, isLoading = edit.saving, enabled = !edit.saving, size = AppButtonSize.Small)
            AppButton("Cancel", vm::cancelEditingName, style = AppButtonStyle.Secondary, enabled = !edit.saving, size = AppButtonSize.Small)
        }
    }
}

@Composable
private fun Sharing(c: SettingsContent, onStopAll: () -> Unit) {
    if (c.shares.isEmpty()) {
        Text("You are not sharing your location.")
    } else {
        c.shares.forEach { share -> ShareRow(share) }
        AppButton(
            "Stop all sharing",
            onStopAll,
            style = AppButtonStyle.Destructive,
            isLoading = c.stopping,
            enabled = !c.stopping,
            modifier = Modifier.padding(top = AppSpacing.small),
        )
    }
    c.stopError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Text(
        "Stopping or leaving can't take back locations others already saw or saved.",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = AppSpacing.small),
    )
}

@Composable
private fun ShareRow(share: MyActiveShareDto) {
    Column(Modifier.padding(bottom = AppSpacing.small)) {
        Text("${share.familyName} · until ${timeOf(share.expiresAt)}", style = MaterialTheme.typography.titleSmall)
        Text(viewersText(share), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Deletion(state: DeletionState, onRequest: () -> Unit) {
    when (state) {
        is DeletionState.Requested -> Text(
            "Deletion requested on ${dateOf(state.requestedAt)}. It is processed by hand.",
        )
        else -> {
            Text("Ask us to delete your account data. Requests are processed by hand.", style = MaterialTheme.typography.bodySmall)
            (state as? DeletionState.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
            AppButton(
                "Request data deletion",
                onRequest,
                style = AppButtonStyle.Secondary,
                isLoading = state == DeletionState.Requesting,
                enabled = state != DeletionState.Requesting,
                modifier = Modifier.padding(top = AppSpacing.small),
            )
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Surface(shape = AppShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.regular)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = AppSpacing.small))
            content()
        }
    }
}

/** "Mai, Bao can see it" or, for a FAMILY share with nobody else yet, who will. */
internal fun viewersText(share: MyActiveShareDto): String {
    val names = share.viewers.map { it.displayName }
    return when {
        names.isNotEmpty() -> "${names.joinToString(", ")} can see it"
        share.visibilityMode == "FAMILY" -> "No one else is in this family yet. New members will see it."
        else -> "None of the people you chose are in this family now."
    }
}

private fun timeOf(iso: String) = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault("?")

private fun dateOf(iso: String) = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}.getOrDefault(iso)
