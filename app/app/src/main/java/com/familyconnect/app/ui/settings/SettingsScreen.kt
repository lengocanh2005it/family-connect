package com.familyconnect.app.ui.settings

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonStyle

private data class ConfirmationSpec(
    val title: String,
    val text: String,
    val onConfirm: () -> Unit,
)

@Composable
internal fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onTemplate: (() -> Unit)? = null,
    onFamilies: () -> Unit = {},
    onSavedPlaces: ((String) -> Unit)? = null,
    onCheckIns: ((String) -> Unit)? = null,
    onContext: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DisposableEffect(vm, context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        fun connected() = manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { vm.networkChanged(false) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { vm.networkChanged(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) }
        }
        manager.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        vm.networkChanged(connected())
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    SettingsContent(state, onBack, vm::refresh, vm::updateName, vm::stopAll, vm::requestDeletion, vm::signOut, onFamilies, onTemplate, onSavedPlaces, onCheckIns, onContext)
}

@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onName: (String) -> Unit,
    onStopAll: (Boolean) -> Unit,
    onDeletion: () -> Unit,
    onSignOut: () -> Unit,
    onFamilies: () -> Unit,
    onTemplate: (() -> Unit)? = null,
    onSavedPlaces: ((String) -> Unit)? = null,
    onCheckIns: ((String) -> Unit)? = null,
    onContext: (() -> Unit)? = null,
) {
    val content = state as? SettingsUiState.Content ?: SettingsUiState.Content(busy = true)
    var name by rememberSaveable(content.profile?.displayName) { mutableStateOf(content.profile?.displayName.orEmpty()) }
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    AppScreenLayout("Settings and Privacy", onBack) {
        onContext?.let { item { AppButton("Context", onClick = it) } }
        if (BuildConfig.DEBUG && onTemplate != null) item { AppButton("State demo", onClick = onTemplate) }
        item { Text("Profile", style = MaterialTheme.typography.headlineSmall) }
        item { AppTextField(name, { name = it }, "Display name", enabled = !content.busy) }
        item { AppButton("Save display name", onClick = { onName(name) }, enabled = !content.busy && name.trim().isNotEmpty()) }
        item { Text("Location access", style = MaterialTheme.typography.headlineSmall) }
        item { Text(if (content.verified) "Verified at last refresh" else "Unverified — connect and refresh to check current permissions.") }
        item { Text(content.privacy?.let { "Last refreshed: ${it.updatedAt}" } ?: "No cached overview. A connection is required to check access.") }
        content.privacy?.let { privacy ->
            item { Text(if (privacy.viewers.isEmpty()) "No permitted viewers at last refresh." else "Current permitted viewers: ${privacy.viewers.joinToString { it.displayName }}") }
            privacy.sessions.forEach { share ->
                item {
                    Text("${share.state} · ${if (share.visibilityMode == "FAMILY") "Family-wide Audience" else "Selected recipients"}\nSession ${share.id}\nFamily ${share.familyId}\n${share.startedAt} — ${share.expiresAt}\nViewers: ${share.viewers.joinToString { it.displayName }.ifEmpty { "None" }}")
                }
            }
        }
        item { AppButton("Refresh privacy", onClick = onRefresh, enabled = !content.busy) }
        if (content.pendingRevoke) {
            item { Text("Stopping is unconfirmed. Local capture and uploads are stopped. Server-side shares may remain active until confirmed.") }
            item { AppButton("Retry Stop All Sharing", onClick = { onStopAll(false) }, enabled = !content.busy) }
        }
        item { AppButton("Stop All Sharing", onClick = { confirmation = "stop" }, enabled = !content.busy) }
        item { Text("Family", style = MaterialTheme.typography.headlineSmall) }
        if (!content.familiesVerified) item { Text("Family membership is unverified. Refresh before managing membership.") }
        content.families.forEach { family ->
            item { Text(if (family.role == FamilyRole.OWNER) "${family.name}: As Owner, transfer ownership or dissolve the Family before leaving." else "${family.name}: As Member, confirm leaving in Family management.") }
        }
        content.families.singleOrNull()?.let { family ->
            onSavedPlaces?.let { open -> item { AppButton("Saved Places", onClick = { open(family.id) }) } }
            onCheckIns?.let { open -> item { AppButton("Check-in & Timeline", onClick = { open(family.id) }) } }
        }
        item { AppButton("Family management", onClick = onFamilies, enabled = !content.busy) }
        item { Text("Data deletion", style = MaterialTheme.typography.headlineSmall) }
        item { Text("Deletion of your Profile and associated personal data is processed manually. Data already viewed, downloaded or captured may remain with recipients. Submitting does not delete data, sign you out or disable your Profile.") }
        content.receipt?.let { receipt -> item { Text("Request ${receipt.requestId}: ${receipt.state}\nReceived ${receipt.createdAt}${receipt.resolvedAt?.let { "\nResolved $it" }.orEmpty()}") } }
        if (content.pendingDeletion) item { Text("Deletion submission is unconfirmed. Retry with the saved request ID.") }
        item { AppButton("Request manual data deletion", onClick = { confirmation = "delete" }, enabled = !content.busy) }
        item { AppButton("Stop All Sharing and Sign Out", onClick = { confirmation = "combined" }, enabled = !content.busy, style = AppButtonStyle.Destructive) }
        item { Text("Sign Out Only ends this Auth Session. Location sharing on the server or other devices may remain active.") }
        item { AppButton("Sign Out Only", onClick = { confirmation = "signout" }, enabled = !content.busy, style = AppButtonStyle.Destructive) }
        content.message?.let { message -> item { Text(message) } }
    }
    AppLoadingOverlay(state is SettingsUiState.Loading)
    confirmation?.let { action ->
        val spec = when (action) {
            "delete" -> ConfirmationSpec(
                "Request manual deletion?",
                "Request manual deletion of ${content.profile?.displayName ?: "your Profile"} and associated personal data? Already viewed, downloaded or captured data may remain. You can continue using the app while processing is pending.",
                onDeletion,
            )
            "signout" -> ConfirmationSpec(
                "Sign Out Only?",
                "This ends only this Auth Session. Server-side shares may remain active, including an unconfirmed stop request.",
                onSignOut,
            )
            "combined" -> ConfirmationSpec(
                "Stop All Sharing?",
                "Local capture and uploads stop immediately. Sign-out waits for server confirmation; retry if stopping is unconfirmed.",
            ) { onStopAll(true) }
            else -> ConfirmationSpec(
                "Stop All Sharing?",
                "Stop local capture and uploads now and revoke all active ShareSessions on every device?",
            ) { onStopAll(false) }
        }
        AppDialog(
            title = spec.title,
            text = spec.text,
            confirmText = "Confirm",
            onConfirm = {
                confirmation = null
                spec.onConfirm()
            },
            onDismissRequest = { confirmation = null },
            dismissText = "Cancel",
            onDismiss = { confirmation = null },
        )
    }
}
