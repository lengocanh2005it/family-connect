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
import androidx.compose.ui.res.stringResource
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
import com.familyconnect.app.R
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
import com.familyconnect.app.ui.common.components.LanguagePicker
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
    val context = LocalContext.current

    // Resolve all strings
    val title = stringResource(R.string.settings_title_full)
    val refreshDesc = stringResource(R.string.settings_refresh)
    val yourProfile = stringResource(R.string.settings_your_profile)
    val displayNameLabel = stringResource(R.string.settings_display_name_hint)
    val displayNameShown = stringResource(R.string.settings_display_name_shown)
    val saveDisplayName = stringResource(R.string.settings_save_display_name)
    val diagnostics = stringResource(R.string.settings_diagnostics)
    val contextLabel = stringResource(R.string.settings_context)
    val contextSupporting = stringResource(R.string.settings_context_supporting)
    val signOutSection = stringResource(R.string.settings_sign_out_section)
    val stopAllAndSignOut = stringResource(R.string.settings_stop_all_and_sign_out)
    val signOutOnly = stringResource(R.string.settings_sign_out_only)
    val signOutOnlyFootnote = stringResource(R.string.settings_sign_out_only_footnote)
    val confirmText = stringResource(R.string.action_confirm)
    val cancelText = stringResource(R.string.action_cancel)
    val message = content.messageResId?.let { stringResource(it) }

    AppScreenLayout(title, onBack, actions = {
        AppIconButton(onClick = onRefresh, enabled = enabled) { Icon(Lucide.RefreshCw, contentDescription = refreshDesc, Modifier.size(20.dp)) }
    }) {
        message?.let { item { Notice(Lucide.ShieldAlert, it, NoticeTone.Neutral) } }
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
                Section(diagnostics) {
                    NavRow(Lucide.Activity, contextLabel, open, supporting = contextSupporting)
                }
            }
        }
        item { DataSection(content.receipt, content.pendingDeletion, enabled) { confirmation = "delete" } }
        item {
            Column {
                Section(signOutSection) {
                    ActionRow(Lucide.MapPinOff, stopAllAndSignOut, enabled, destructive = true) { confirmation = "combined" }
                    RowDivider()
                    ActionRow(Lucide.LogOut, signOutOnly, enabled, destructive = true) { confirmation = "signout" }
                }
                Footnote(signOutOnlyFootnote)
            }
        }
        item {
            Column {
                SectionLabel(stringResource(R.string.settings_language))
                ShareCard {
                    LanguagePicker()
                }
            }
        }
    }
    AppLoadingOverlay(state is SettingsUiState.Loading)
    confirmation?.let { action ->
        val spec = when (action) {
            "delete" -> ConfirmationSpec(
                stringResource(R.string.settings_confirm_delete_title),
                stringResource(R.string.settings_confirm_delete_text, content.profile?.displayName ?: stringResource(R.string.settings_your_profile_lower)),
                destructive = false,
                onDeletion,
            )
            "signout" -> ConfirmationSpec(
                stringResource(R.string.settings_confirm_signout_title),
                stringResource(R.string.settings_confirm_signout_text),
                destructive = true,
                onSignOut,
            )
            "combined" -> ConfirmationSpec(
                stringResource(R.string.settings_confirm_stop_title),
                stringResource(R.string.settings_confirm_stop_text_combined),
                destructive = true,
            ) { onStopAll(true) }
            else -> ConfirmationSpec(
                stringResource(R.string.settings_confirm_stop_title),
                stringResource(R.string.settings_confirm_stop_text),
                destructive = true,
            ) { onStopAll(false) }
        }
        AppDialog(
            title = spec.title,
            text = spec.text,
            confirmText = confirmText,
            onConfirm = {
                confirmation = null
                spec.onConfirm()
            },
            onDismissRequest = { confirmation = null },
            dismissText = cancelText,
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
    val yourProfile = stringResource(R.string.settings_your_profile)
    val displayNameLabel = stringResource(R.string.settings_display_name_hint)
    val displayNameShown = stringResource(R.string.settings_display_name_shown)
    val saveDisplayName = stringResource(R.string.settings_save_display_name)

    ShareCard {
        Row(
            Modifier.fillMaxWidth().padding(AppSpacing.regular),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(displayName)
            Column(Modifier.weight(1f).padding(start = AppSpacing.medium)) {
                Text(
                    displayName?.takeIf { it.isNotBlank() } ?: yourProfile,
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
            Text(displayNameLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AppTextField(name, onNameChange, displayNameLabel, enabled = enabled)
            Text(
                displayNameShown,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppButton(
                saveDisplayName,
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
    val stoppingUnconfirmed = stringResource(R.string.settings_stopping_unconfirmed)
    val retryStopAll = stringResource(R.string.settings_retry_stop_all)
    val locationSharing = stringResource(R.string.settings_location_sharing)
    val verified = stringResource(R.string.settings_verified)
    val unverified = stringResource(R.string.settings_unverified)
    val whoCanSeeYou = stringResource(R.string.settings_who_can_see_you)
    val connectToCheck = stringResource(R.string.settings_connect_to_check)
    val noOneAtLastRefresh = stringResource(R.string.settings_no_one_at_last_refresh)
    val lastChecked = stringResource(R.string.settings_last_checked)
    val verifiedAtLastRefresh = stringResource(R.string.settings_verified_at_last_refresh)
    val unverifiedConnect = stringResource(R.string.settings_unverified_connect)
    val never = stringResource(R.string.settings_never)
    val refreshPrivacy = stringResource(R.string.settings_refresh_privacy)
    val stopAllSharing = stringResource(R.string.settings_stop_all_sharing)
    val noCachedOverview = stringResource(R.string.settings_no_cached_overview)
    val stoppingRevokes = stringResource(R.string.settings_stopping_revokes)

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
        if (content.pendingRevoke) {
            Notice(
                Lucide.TriangleAlert,
                stoppingUnconfirmed,
                NoticeTone.Warning,
            ) {
                AppButton(retryStopAll, onClick = onRetryStop, style = AppButtonStyle.Secondary, size = AppButtonSize.Small, enabled = enabled)
            }
        }
        Column {
            SectionLabel(locationSharing, trailing = if (content.verified) verified else unverified)
            ShareCard {
                InfoRow(
                    Lucide.Eye,
                    whoCanSeeYou,
                    supporting = when {
                        privacy == null -> connectToCheck
                        privacy.viewers.isEmpty() -> noOneAtLastRefresh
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
                    lastChecked,
                    supporting = if (content.verified) verifiedAtLastRefresh else unverifiedConnect,
                ) { ValueText(privacy?.let { formatStamp(it.updatedAt) } ?: never) }
                RowDivider()
                ActionRow(Lucide.RefreshCw, refreshPrivacy, enabled, onClick = onRefresh)
                RowDivider()
                ActionRow(Lucide.MapPinOff, stopAllSharing, enabled, destructive = true, onClick = onStopAll)
            }
            Footnote(
                if (privacy == null) noCachedOverview
                else stoppingRevokes,
            )
        }
    }
}

@Composable
private fun ShareRow(share: PrivacyShareDto) {
    val familyWideAudience = stringResource(R.string.settings_family_wide_audience)
    val selectedRecipients = stringResource(R.string.settings_selected_recipients)
    val noViewers = stringResource(R.string.settings_no_viewers)

    val audience = if (share.visibilityMode == "FAMILY") familyWideAudience else selectedRecipients
    val viewers = share.viewers.joinToString { it.displayName }.ifEmpty { noViewers }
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
    val familyLabel = stringResource(R.string.settings_family)
    val savedPlaces = stringResource(R.string.settings_saved_places)
    val checkinTimeline = stringResource(R.string.settings_checkin_timeline)
    val familyManagement = stringResource(R.string.settings_family_management)
    val familyUnverified = stringResource(R.string.settings_family_unverified)
    val notInFamily = stringResource(R.string.settings_not_in_family)
    val ownerTransfer = stringResource(R.string.settings_owner_transfer)
    val memberLeave = stringResource(R.string.settings_member_leave)

    Column {
        SectionLabel(familyLabel)
        ShareCard {
            content.families.forEach { family ->
                FamilyRow(family)
                RowDivider()
            }
            single?.let { family ->
                onSavedPlaces?.let { open ->
                    NavRow(Lucide.Bookmark, savedPlaces, { open(family.id) })
                    RowDivider()
                }
                onCheckIns?.let { open ->
                    NavRow(Lucide.History, checkinTimeline, { open(family.id) })
                    RowDivider()
                }
            }
            NavRow(Lucide.Users, familyManagement, onFamilies, enabled = enabled)
        }
        Footnote(
            when {
                !content.familiesVerified -> familyUnverified
                content.families.isEmpty() -> notInFamily
                content.families.any { it.role == FamilyRole.OWNER } -> ownerTransfer
                else -> memberLeave
            },
        )
    }
}

@Composable
private fun FamilyRow(family: MyFamily) {
    val owner = family.role == FamilyRole.OWNER
    val ownerText = stringResource(R.string.settings_owner)
    val memberText = stringResource(R.string.settings_member)

    InfoRow(
        if (owner) Lucide.Crown else Lucide.House,
        family.name,
    ) { ValueText(if (owner) ownerText else memberText) }
}

@Composable
private fun DataSection(receipt: DeletionReceiptDto?, pending: Boolean, enabled: Boolean, onRequest: () -> Unit) {
    val yourData = stringResource(R.string.settings_your_data)
    val deletionRequest = stringResource(R.string.settings_deletion_request)
    val received = stringResource(R.string.settings_received)
    val resolved = stringResource(R.string.settings_resolved)
    val submissionUnconfirmed = stringResource(R.string.settings_submission_unconfirmed)
    val retryWithId = stringResource(R.string.settings_retry_with_id)
    val requestDeletion = stringResource(R.string.settings_request_deletion)
    val deletionFootnote = stringResource(R.string.settings_deletion_footnote)

    Column {
        SectionLabel(yourData)
        ShareCard {
            receipt?.let {
                InfoRow(
                    Lucide.FileText,
                    deletionRequest,
                    supporting = "${String.format(received, formatStamp(it.createdAt))}${it.resolvedAt?.let { at -> " · " + String.format(resolved, formatStamp(at)) }.orEmpty()}\n${it.requestId}",
                ) { StateChip(it.state) }
                RowDivider()
            }
            if (pending) {
                InfoRow(Lucide.Clock, submissionUnconfirmed, supporting = retryWithId) {}
                RowDivider()
            }
            NavRow(Lucide.Trash2, requestDeletion, onRequest, enabled = enabled)
        }
        Footnote(deletionFootnote)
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

@Composable
private fun formatStamp(iso: String): String {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val locale = configuration.locales[0]
    val format = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
    return runCatching { format.format(Instant.parse(iso).atZone(ZoneId.systemDefault())) }.getOrDefault(iso)
}
