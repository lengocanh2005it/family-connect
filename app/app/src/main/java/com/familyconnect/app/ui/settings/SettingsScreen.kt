package com.familyconnect.app.ui.settings

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Crown
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.History
import com.composables.icons.lucide.House
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.MapPinOff
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Users
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.profile.DeletionReceiptDto
import com.familyconnect.app.api.profile.PrivacyShareDto
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ConfirmationSpec(
    val title: String,
    val text: String,
    val destructive: Boolean,
    val onConfirm: () -> Unit,
)

@Composable
internal fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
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
    SettingsContent(state, onBack, vm::refresh, vm::updateName, vm::stopAll, vm::requestDeletion, vm::signOut, onFamilies, onSavedPlaces, onCheckIns, onContext)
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
    onSavedPlaces: ((String) -> Unit)? = null,
    onCheckIns: ((String) -> Unit)? = null,
    onContext: (() -> Unit)? = null,
) {
    val content = state as? SettingsUiState.Content ?: SettingsUiState.Content(busy = true)
    var name by rememberSaveable(content.profile?.displayName) { mutableStateOf(content.profile?.displayName.orEmpty()) }
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    val enabled = !content.busy
    AppScreenLayout("Settings and Privacy", onBack, actions = {
        AppIconButton(onClick = onRefresh, enabled = enabled) { Icon(Lucide.RefreshCw, contentDescription = "Refresh", Modifier.size(20.dp)) }
    }) {
        content.message?.let { message -> item { Notice(Lucide.ShieldAlert, message, NoticeTone.Neutral) } }
        item {
            ProfileCard(
                displayName = content.profile?.displayName,
                email = content.profile?.email,
                name = name,
                onNameChange = { name = it },
                onSave = { onName(name) },
                enabled = enabled,
                changed = name.trim().isNotEmpty() && name.trim() != content.profile?.displayName.orEmpty(),
            )
        }
        item {
            LocationSection(
                content = content,
                enabled = enabled,
                onRefresh = onRefresh,
                onRetryStop = { onStopAll(false) },
                onStopAll = { confirmation = "stop" },
            )
        }
        item { FamilySection(content, enabled, onFamilies, onSavedPlaces, onCheckIns) }
        onContext?.let { open ->
            item {
                Section("Diagnostics") {
                    NavRow(Lucide.Activity, "Context", open, supporting = "Update interval, sync and permissions")
                }
            }
        }
        item { DataSection(content.receipt, content.pendingDeletion, enabled) { confirmation = "delete" } }
        item {
            Column {
                Section("Sign out") {
                    ActionRow(Lucide.MapPinOff, "Stop All Sharing and Sign Out", enabled, destructive = true) { confirmation = "combined" }
                    RowDivider()
                    ActionRow(Lucide.LogOut, "Sign Out Only", enabled, destructive = true) { confirmation = "signout" }
                }
                Footnote("Sign Out Only ends this Auth Session. Location sharing on the server or other devices may remain active.")
            }
        }
    }
    AppLoadingOverlay(state is SettingsUiState.Loading)
    confirmation?.let { action ->
        val spec = when (action) {
            "delete" -> ConfirmationSpec(
                "Request manual deletion?",
                "Request manual deletion of ${content.profile?.displayName ?: "your Profile"} and associated personal data? Already viewed, downloaded or captured data may remain. You can continue using the app while processing is pending.",
                destructive = false,
                onDeletion,
            )
            "signout" -> ConfirmationSpec(
                "Sign Out Only?",
                "This ends only this Auth Session. Server-side shares may remain active, including an unconfirmed stop request.",
                destructive = true,
                onSignOut,
            )
            "combined" -> ConfirmationSpec(
                "Stop All Sharing?",
                "Local capture and uploads stop immediately. Sign-out waits for server confirmation; retry if stopping is unconfirmed.",
                destructive = true,
            ) { onStopAll(true) }
            else -> ConfirmationSpec(
                "Stop All Sharing?",
                "Stop local capture and uploads now and revoke all active ShareSessions on every device?",
                destructive = true,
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
            confirmStyle = if (spec.destructive) AppDialogConfirmStyle.Destructive else AppDialogConfirmStyle.Primary,
        )
    }
}

@Composable
private fun ProfileCard(
    displayName: String?,
    email: String?,
    name: String,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    enabled: Boolean,
    changed: Boolean,
) {
    ShareCard {
        Row(
            Modifier.fillMaxWidth().padding(AppSpacing.regular),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(displayName)
            Column(Modifier.weight(1f).padding(start = AppSpacing.medium)) {
                Text(
                    displayName?.takeIf { it.isNotBlank() } ?: "Your Profile",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                email?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        HorizontalDivider(color = dividerColor())
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text("Display name", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AppTextField(name, onNameChange, "Display name", enabled = enabled)
            Text(
                "Shown to your Family on the map and in Moments.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppButton(
                "Save display name",
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
                style = AppButtonStyle.Outlined,
                size = AppButtonSize.Small,
                enabled = enabled && changed,
            )
        }
    }
}

@Composable
private fun Avatar(displayName: String?) {
    val initials = displayName.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier.size(52.dp).background(MaterialTheme.colorScheme.secondary, AppShapes.pill),
        contentAlignment = Alignment.Center,
    ) {
        if (initials.isEmpty()) {
            Icon(Lucide.User, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondary)
        } else {
            Text(initials, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondary)
        }
    }
}

@Composable
private fun LocationSection(
    content: SettingsUiState.Content,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onRetryStop: () -> Unit,
    onStopAll: () -> Unit,
) {
    val privacy = content.privacy
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
        if (content.pendingRevoke) {
            Notice(
                Lucide.TriangleAlert,
                "Stopping is unconfirmed. Local capture and uploads are stopped. Server-side shares may remain active until confirmed.",
                NoticeTone.Warning,
            ) {
                AppButton("Retry Stop All Sharing", onClick = onRetryStop, style = AppButtonStyle.Secondary, size = AppButtonSize.Small, enabled = enabled)
            }
        }
        Column {
            SectionLabel("Location sharing", trailing = if (content.verified) "Verified" else "Unverified")
            ShareCard {
                InfoRow(
                    Lucide.Eye,
                    "Who can see you",
                    supporting = when {
                        privacy == null -> "Connect and refresh to check"
                        privacy.viewers.isEmpty() -> "No one at last refresh"
                        else -> privacy.viewers.joinToString { it.displayName }
                    },
                ) { ValueText(privacy?.viewers?.size?.toString() ?: "—") }
                privacy?.sessions?.forEach { share ->
                    RowDivider()
                    ShareRow(share)
                }
                RowDivider()
                InfoRow(
                    if (content.verified) Lucide.ShieldCheck else Lucide.ShieldAlert,
                    "Last checked",
                    supporting = if (content.verified) "Verified at last refresh" else "Unverified — connect and refresh to check current permissions.",
                ) { ValueText(privacy?.let { formatStamp(it.updatedAt) } ?: "Never") }
                RowDivider()
                ActionRow(Lucide.RefreshCw, "Refresh privacy", enabled, onClick = onRefresh)
                RowDivider()
                ActionRow(Lucide.MapPinOff, "Stop All Sharing", enabled, destructive = true, onClick = onStopAll)
            }
            Footnote(
                if (privacy == null) "No cached overview. A connection is required to check access."
                else "Stopping revokes every active share on all your devices.",
            )
        }
    }
}

@Composable
private fun ShareRow(share: PrivacyShareDto) {
    val audience = if (share.visibilityMode == "FAMILY") "Family-wide Audience" else "Selected recipients"
    val viewers = share.viewers.joinToString { it.displayName }.ifEmpty { "No viewers" }
    InfoRow(
        Lucide.MapPin,
        audience,
        supporting = "${formatStamp(share.startedAt)} – ${formatStamp(share.expiresAt)}\n$viewers",
    ) { StateChip(share.state) }
}

@Composable
private fun FamilySection(
    content: SettingsUiState.Content,
    enabled: Boolean,
    onFamilies: () -> Unit,
    onSavedPlaces: ((String) -> Unit)?,
    onCheckIns: ((String) -> Unit)?,
) {
    val single = content.families.singleOrNull()
    Column {
        SectionLabel("Family")
        ShareCard {
            content.families.forEach { family ->
                FamilyRow(family)
                RowDivider()
            }
            single?.let { family ->
                onSavedPlaces?.let { open ->
                    NavRow(Lucide.Bookmark, "Saved Places", { open(family.id) })
                    RowDivider()
                }
                onCheckIns?.let { open ->
                    NavRow(Lucide.History, "Check-in & Timeline", { open(family.id) })
                    RowDivider()
                }
            }
            NavRow(Lucide.Users, "Family management", onFamilies, enabled = enabled)
        }
        Footnote(
            when {
                !content.familiesVerified -> "Family membership is unverified. Refresh before managing membership."
                content.families.isEmpty() -> "You are not in a Family yet."
                content.families.any { it.role == FamilyRole.OWNER } -> "As Owner, transfer ownership or dissolve the Family before leaving."
                else -> "As Member, confirm leaving in Family management."
            },
        )
    }
}

@Composable
private fun FamilyRow(family: MyFamily) {
    val owner = family.role == FamilyRole.OWNER
    InfoRow(
        if (owner) Lucide.Crown else Lucide.House,
        family.name,
    ) { ValueText(if (owner) "Owner" else "Member") }
}

@Composable
private fun DataSection(receipt: DeletionReceiptDto?, pending: Boolean, enabled: Boolean, onRequest: () -> Unit) {
    Column {
        SectionLabel("Your data")
        ShareCard {
            receipt?.let {
                InfoRow(
                    Lucide.FileText,
                    "Deletion request",
                    supporting = "Received ${formatStamp(it.createdAt)}${it.resolvedAt?.let { at -> " · Resolved ${formatStamp(at)}" }.orEmpty()}\n${it.requestId}",
                ) { StateChip(it.state) }
                RowDivider()
            }
            if (pending) {
                InfoRow(Lucide.Clock, "Submission unconfirmed", supporting = "Retry with the saved request ID.") {}
                RowDivider()
            }
            NavRow(Lucide.Trash2, "Request manual data deletion", onRequest, enabled = enabled)
        }
        Footnote("Deletion of your Profile and associated personal data is processed manually. Data already viewed, downloaded or captured may remain with recipients. Submitting does not delete data, sign you out or disable your Profile.")
    }
}

private enum class NoticeTone { Neutral, Warning }

@Composable
private fun Notice(icon: ImageVector, text: String, tone: NoticeTone, action: (@Composable () -> Unit)? = null) {
    val warning = tone == NoticeTone.Warning
    Surface(
        shape = AppShapes.card,
        color = if (warning) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(AppSpacing.regular)) {
            Icon(
                icon,
                null,
                Modifier.size(20.dp),
                tint = if (warning) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(start = AppSpacing.medium), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (warning) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                action?.invoke()
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        SectionLabel(title)
        ShareCard { content() }
    }
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    label: String,
    supporting: String? = null,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = AppSpacing.medium)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
private fun NavRow(icon: ImageVector, label: String, onClick: () -> Unit, supporting: String? = null, enabled: Boolean = true) {
    Box(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        InfoRow(icon, label, supporting) {
            Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, enabled: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    val base = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val color = if (enabled) base else base.copy(alpha = 0.38f)
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = color)
        Text(label, Modifier.padding(start = AppSpacing.medium), style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun StateChip(state: String) {
    val active = state.equals("ACTIVE", ignoreCase = true)
    Text(
        state.lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) },
        Modifier
            .background(if (active) ActiveContainer else MaterialTheme.colorScheme.surfaceContainer, AppShapes.pill)
            .padding(horizontal = AppSpacing.small + 2.dp, vertical = AppSpacing.tiny),
        style = MaterialTheme.typography.labelMedium,
        color = if (active) ActiveGreen else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ValueText(value: String) {
    Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = AppSpacing.regular + 20.dp + AppSpacing.medium), color = dividerColor())
}

@Composable
private fun dividerColor() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

@Composable
private fun Footnote(text: String) {
    Text(
        text,
        Modifier.padding(start = AppSpacing.tiny, end = AppSpacing.tiny, top = AppSpacing.small),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val ActiveGreen = Color(0xFF1F7A45)
private val ActiveContainer = Color(0xFFE3F3E8)

private val StampFormat = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

private fun formatStamp(iso: String): String =
    runCatching { StampFormat.format(Instant.parse(iso).atZone(ZoneId.systemDefault())) }.getOrDefault(iso)
