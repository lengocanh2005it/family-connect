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
import androidx.compose.ui.platform.LocalConfiguration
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
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.PrivacyShareDto
import com.familyconnect.app.ui.common.components.AppActionRow
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppInfoRow
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppRowDivider
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.AvatarPhoto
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.clip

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
    // The Photo Picker needs no storage permission.
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.changePhoto(it.toString()) }
    }
    SettingsContent(
        state, onBack, vm::refresh, vm::updateName, vm::stopAll, vm::requestDeletion, vm::signOut, onFamilies, onSavedPlaces, onCheckIns, onContext,
        onChoosePhoto = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onRemovePhoto = vm::removePhoto,
    )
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
    onChoosePhoto: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
) {
    val content = state as? SettingsUiState.Content ?: SettingsUiState.Content(busy = true)
    var name by rememberSaveable(content.profile?.displayName) { mutableStateOf(content.profile?.displayName.orEmpty()) }
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    val enabled = !content.busy
    val message = content.messageResId?.let { stringResource(it) }

    AppScreenLayout(stringResource(R.string.settings_title_full), onBack, actions = {
        AppIconButton(onClick = onRefresh, enabled = enabled) { Icon(Lucide.RefreshCw, contentDescription = stringResource(R.string.settings_refresh), Modifier.size(20.dp)) }
    }) {
        message?.let { item { Notice(Lucide.ShieldAlert, it, NoticeTone.Neutral) } }
        item {
            ProfileCard(
                profile = content.profile,
                onChoosePhoto = onChoosePhoto,
                onRemovePhoto = onRemovePhoto,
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
                Section(stringResource(R.string.settings_diagnostics)) {
                    NavRow(Lucide.Activity, stringResource(R.string.settings_context), open, supporting = stringResource(R.string.settings_context_supporting))
                }
            }
        }
        item { DataSection(content.receipt, content.pendingDeletion, enabled) { confirmation = "delete" } }
        item {
            Column {
                Section(stringResource(R.string.settings_sign_out_section)) {
                    AppActionRow(Lucide.MapPinOff, stringResource(R.string.settings_stop_all_and_sign_out), enabled, destructive = true) { confirmation = "combined" }
                    AppRowDivider()
                    AppActionRow(Lucide.LogOut, stringResource(R.string.settings_sign_out_only), enabled, destructive = true) { confirmation = "signout" }
                }
                Footnote(stringResource(R.string.settings_sign_out_only_footnote))
            }
        }
        item {
            Column {
                SectionLabel(stringResource(R.string.settings_language))
                ShareCard {
                    LanguagePicker(Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small), showTitle = false)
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
            confirmText = stringResource(R.string.action_confirm),
            onConfirm = {
                confirmation = null
                spec.onConfirm()
            },
            onDismissRequest = { confirmation = null },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { confirmation = null },
            confirmStyle = if (spec.destructive) AppDialogConfirmStyle.Destructive else AppDialogConfirmStyle.Primary,
        )
    }
}

@Composable
private fun ProfileCard(
    profile: OwnProfileDto?,
    onChoosePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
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
            Avatar(profile)
            Column(Modifier.weight(1f).padding(start = AppSpacing.medium)) {
                Text(
                    profile?.displayName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.settings_your_profile),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                profile?.email?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (profile != null) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.regular),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                val hasPhoto = profile.avatarVersion != null
                AppButton(
                    stringResource(if (hasPhoto) R.string.settings_change_photo else R.string.settings_add_photo),
                    onClick = onChoosePhoto,
                    style = AppButtonStyle.Outlined,
                    size = AppButtonSize.Small,
                    enabled = enabled,
                )
                if (hasPhoto) AppButton(
                    stringResource(R.string.settings_remove_photo),
                    onClick = onRemovePhoto,
                    style = AppButtonStyle.Outlined,
                    size = AppButtonSize.Small,
                    enabled = enabled,
                )
            }
        }
        HorizontalDivider(color = dividerColor())
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(stringResource(R.string.settings_display_name_hint), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AppTextField(name, onNameChange, stringResource(R.string.settings_display_name_hint), enabled = enabled)
            Text(
                stringResource(R.string.settings_display_name_shown),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppButton(
                stringResource(R.string.settings_save_display_name),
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
private fun Avatar(profile: OwnProfileDto?) {
    val initials = profile?.displayName.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier.size(52.dp).clip(AppShapes.pill).background(MaterialTheme.colorScheme.secondary, AppShapes.pill),
        contentAlignment = Alignment.Center,
    ) {
        if (initials.isEmpty()) {
            Icon(Lucide.User, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondary)
        } else {
            Text(initials, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondary)
        }
        AvatarPhoto(profile?.id, profile?.avatarVersion)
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
                stringResource(R.string.settings_stopping_unconfirmed),
                NoticeTone.Warning,
            ) {
                AppButton(stringResource(R.string.settings_retry_stop_all), onClick = onRetryStop, style = AppButtonStyle.Secondary, size = AppButtonSize.Small, enabled = enabled)
            }
        }
        Column {
            SectionLabel(stringResource(R.string.settings_location_sharing), trailing = stringResource(if (content.verified) R.string.settings_verified else R.string.settings_unverified))
            ShareCard {
                AppInfoRow(
                    Lucide.Eye,
                    stringResource(R.string.settings_who_can_see_you),
                    supporting = when {
                        privacy == null -> stringResource(R.string.settings_connect_to_check)
                        privacy.viewers.isEmpty() -> stringResource(R.string.settings_no_one_at_last_refresh)
                        else -> privacy.viewers.joinToString { it.displayName }
                    },
                ) { ValueText(privacy?.viewers?.size?.toString() ?: "—") }
                privacy?.sessions?.forEach { share ->
                    AppRowDivider()
                    ShareRow(share)
                }
                AppRowDivider()
                AppInfoRow(
                    if (content.verified) Lucide.ShieldCheck else Lucide.ShieldAlert,
                    stringResource(R.string.settings_last_checked),
                    supporting = stringResource(if (content.verified) R.string.settings_verified_at_last_refresh else R.string.settings_unverified_connect),
                ) { ValueText(privacy?.let { formatStamp(it.updatedAt) } ?: stringResource(R.string.settings_never)) }
                AppRowDivider()
                AppActionRow(Lucide.RefreshCw, stringResource(R.string.settings_refresh_privacy), enabled, onClick = onRefresh)
                AppRowDivider()
                AppActionRow(Lucide.MapPinOff, stringResource(R.string.settings_stop_all_sharing), enabled, destructive = true, onClick = onStopAll)
            }
            Footnote(
                if (privacy == null) stringResource(R.string.settings_no_cached_overview)
                else stringResource(R.string.settings_stopping_revokes),
            )
        }
    }
}

@Composable
private fun ShareRow(share: PrivacyShareDto) {
    AppInfoRow(
        Lucide.MapPin,
        stringResource(if (share.visibilityMode == "FAMILY") R.string.settings_family_wide_audience else R.string.settings_selected_recipients),
        supporting = "${formatStamp(share.startedAt)} – ${formatStamp(share.expiresAt)}\n${if (share.viewers.isEmpty()) stringResource(R.string.settings_no_viewers) else share.viewers.joinToString { it.displayName }}",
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
        SectionLabel(stringResource(R.string.settings_family))
        ShareCard {
            content.families.forEach { family ->
                FamilyRow(family)
                AppRowDivider()
            }
            single?.let { family ->
                onSavedPlaces?.let { open ->
                    NavRow(Lucide.Bookmark, stringResource(R.string.settings_saved_places), { open(family.id) })
                    AppRowDivider()
                }
                onCheckIns?.let { open ->
                    NavRow(Lucide.History, stringResource(R.string.settings_checkin_timeline), { open(family.id) })
                    AppRowDivider()
                }
            }
            NavRow(Lucide.Users, stringResource(R.string.settings_family_management), onFamilies, enabled = enabled)
        }
        Footnote(
            when {
                !content.familiesVerified -> stringResource(R.string.settings_family_unverified)
                content.families.isEmpty() -> stringResource(R.string.settings_not_in_family)
                content.families.any { it.role == FamilyRole.OWNER } -> stringResource(R.string.settings_owner_transfer)
                else -> stringResource(R.string.settings_member_leave)
            },
        )
    }
}

@Composable
private fun FamilyRow(family: MyFamily) {
    val owner = family.role == FamilyRole.OWNER

    AppInfoRow(
        if (owner) Lucide.Crown else Lucide.House,
        family.name,
    ) { ValueText(stringResource(if (owner) R.string.settings_owner else R.string.settings_member)) }
}

@Composable
private fun DataSection(receipt: DeletionReceiptDto?, pending: Boolean, enabled: Boolean, onRequest: () -> Unit) {
    Column {
        SectionLabel(stringResource(R.string.settings_your_data))
        ShareCard {
            receipt?.let {
                AppInfoRow(
                    Lucide.FileText,
                    stringResource(R.string.settings_deletion_request),
                    supporting = "${stringResource(R.string.settings_received, formatStamp(it.createdAt))}${it.resolvedAt?.let { at -> " · " + stringResource(R.string.settings_resolved, formatStamp(at)) }.orEmpty()}\n${it.requestId}",
                ) { StateChip(it.state) }
                AppRowDivider()
            }
            if (pending) {
                AppInfoRow(Lucide.Clock, stringResource(R.string.settings_submission_unconfirmed), supporting = stringResource(R.string.settings_retry_with_id)) {}
                AppRowDivider()
            }
            NavRow(Lucide.Trash2, stringResource(R.string.settings_request_deletion), onRequest, enabled = enabled)
        }
        Footnote(stringResource(R.string.settings_deletion_footnote))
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
private fun NavRow(icon: ImageVector, label: String, onClick: () -> Unit, supporting: String? = null, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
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
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    val format = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
    return runCatching { format.format(Instant.parse(iso).atZone(ZoneId.systemDefault())) }.getOrDefault(iso)
}
