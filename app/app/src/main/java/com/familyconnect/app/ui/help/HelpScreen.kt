package com.familyconnect.app.ui.help

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.HandHelping
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.UserPlus
import com.composables.icons.lucide.WifiOff
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.R
import com.familyconnect.app.core.help.HelpDelivery
import com.familyconnect.app.core.help.HelpRequest
import com.familyconnect.app.ui.chat.MESSAGE_MAX_LENGTH
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppEmptyState
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocationSnapshotRow
import com.familyconnect.app.ui.common.components.OfflineBanner
import com.familyconnect.app.ui.common.formatting.accuracyLabel
import com.familyconnect.app.ui.common.formatting.capturedLabel
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.formatting.coordinatesLabel
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import com.familyconnect.app.ui.moments.capture.components.CaptureMiniMap
import com.familyconnect.app.ui.moments.capture.components.rememberPlaceName
import com.familyconnect.app.ui.moments.capture.components.toFix

internal val HELP_DISCLAIMER = UiText(R.string.help_disclaimer)

@Composable
internal fun HelpScreen(vm: HelpViewModel, onBack: () -> Unit, onFamilies: () -> Unit, onChat: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    val context = LocalContext.current
    fun precision(): Boolean? = when {
        ContextCompat.checkSelfPermission(context, ACCESS_FINE_LOCATION) == PERMISSION_GRANTED -> true
        ContextCompat.checkSelfPermission(context, ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED -> false
        else -> null
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.captureLocation(precision())
    }
    HelpContent(
        state = state,
        onBack = onBack,
        onLoad = vm::load,
        onFamilies = onFamilies,
        onText = vm::updateText,
        onLocation = {
            val precise = precision()
            if (precise != null) vm.captureLocation(precise)
            else permission.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        },
        onRemoveLocation = vm::removeLocation,
        onReview = vm::review,
        onCancel = vm::cancelConfirmation,
        onConfirm = {
            if ((state as? HelpUiState.Ready)?.location != null && precision() == null) {
                vm.cancelConfirmation()
                vm.captureLocation(null)
            } else vm.confirm()
        },
        onRetry = vm::retry,
        onChat = onChat,
        offlineBanner = { OfflineBanner(Modifier.padding(bottom = AppSpacing.regular)) },
        locationMap = { snapshot ->
            CaptureMiniMap(
                snapshot.toFix(),
                Modifier.fillMaxWidth().height(140.dp),
                showStaticPin = true,
            )
        },
        placeName = { rememberPlaceName(it).value },
    )
}

@Composable
internal fun HelpContent(
    state: HelpUiState,
    onBack: () -> Unit,
    onLoad: () -> Unit,
    onFamilies: () -> Unit,
    onText: (String) -> Unit,
    onLocation: () -> Unit,
    onRemoveLocation: () -> Unit,
    onReview: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onRetry: (String) -> Unit,
    onChat: (String) -> Unit,
    offlineBanner: @Composable () -> Unit = {},
    locationMap: @Composable (LocationSnapshotDto) -> Unit = {},
    placeName: @Composable (LocationSnapshotDto) -> String? = { null },
) {
    val ready = state as? HelpUiState.Ready
    val locationName = ready?.location?.let { placeName(it) }
    AppScreenLayout(
        title = stringResource(R.string.help_title),
        onBack = onBack,
        bottomBar = { ready?.let { HelpActionBar(it, onReview, onRetry) } },
    ) {
        item {
            Column {
                offlineBanner()
                HelpIntroCard(ready?.family?.name)
            }
        }
        when (state) {
            HelpUiState.Loading -> Unit
            HelpUiState.NoFamily -> item {
                AppEmptyState(
                    icon = Lucide.UserPlus,
                    title = stringResource(R.string.help_no_family_title),
                    body = stringResource(R.string.help_no_family_body),
                    action = stringResource(R.string.help_family_management),
                    onAction = onFamilies,
                )
            }
            HelpUiState.LoadError -> item {
                AppEmptyState(
                    icon = Lucide.WifiOff,
                    title = stringResource(R.string.help_load_error_title),
                    body = stringResource(R.string.help_load_error_body),
                    action = stringResource(R.string.help_retry_loading_family),
                    onAction = onLoad,
                )
            }
            is HelpUiState.Ready -> {
                val editable = !state.sending && !state.confirming && state.retryRequest == null
                state.retryRequest?.let { request ->
                    item {
                        Column {
                            SectionLabel(stringResource(R.string.help_unconfirmed_request))
                            HelpRequestCard(request, placeName, unconfirmed = true)
                        }
                    }
                }
                item { HelpMessageSection(state.text, editable, onText) }
                item {
                    Column {
                        SectionLabel(stringResource(R.string.help_location), trailing = stringResource(R.string.help_optional))
                        HelpLocationCard(state, editable, onLocation, onRemoveLocation, locationName, locationMap)
                    }
                }
                item {
                    AppActionCard(
                        icon = Lucide.MessageCircle,
                        title = stringResource(R.string.help_open_family_chat),
                        subtitle = stringResource(R.string.help_chat_subtitle),
                        onClick = { onChat(state.family.id) },
                    )
                }
                if (state.requests.isNotEmpty()) {
                    item {
                        Column(Modifier.padding(top = AppSpacing.small)) {
                            SectionLabel(stringResource(R.string.help_requests_on_phone))
                            Text(
                                stringResource(R.string.help_requests_retention),
                                modifier = Modifier.padding(horizontal = AppSpacing.tiny),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(state.requests, key = { it.clientMessageId }) { request ->
                        HelpRequestCard(
                            request,
                            placeName,
                            retryEnabled = !state.sending && !state.confirming && !state.locating,
                            onRetry = onRetry,
                        )
                    }
                }
            }
        }
    }
    AppLoadingOverlay(state == HelpUiState.Loading)
    if (ready?.confirming == true) {
        AppConfirmationDialog(
            onDismissRequest = onCancel,
            title = stringResource(R.string.help_confirmation_title),
            text = stringResource(
                R.string.help_confirmation_body,
                ready.family.name,
                ready.text.trim(),
                ready.location?.let { locationDescription(it, locationName).resolve() } ?: stringResource(R.string.help_no_location_attached),
                HELP_DISCLAIMER.resolve(),
            ),
            confirmText = stringResource(R.string.help_confirm_send),
            onConfirm = onConfirm,
            illustration = rememberVectorPainter(Lucide.HandHelping),
        )
    }
}

@Composable
private fun HelpActionBar(state: HelpUiState.Ready, onReview: () -> Unit, onRetry: (String) -> Unit) {
    val retry = state.retryRequest
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular, bottom = AppSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        state.notice?.let { HelpNotice(it, state.noticeFailed) }
        AppButton(
            text = stringResource(if (retry == null) R.string.help_review_request else R.string.help_retry_request),
            onClick = { if (retry == null) onReview() else onRetry(retry.clientMessageId) },
            modifier = Modifier.fillMaxWidth(),
            size = AppButtonSize.Large,
            enabled = retry != null || state.canReview,
            isLoading = state.sending,
        )
    }
}

@Composable
private fun HelpNotice(text: UiText, failed: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = AppShapes.small,
        color = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
        contentColor = if (failed) colors.onErrorContainer else colors.onSurface,
    ) {
        IconText(if (failed) Lucide.CircleAlert else Lucide.Info, text.resolve())
    }
}

@Composable
private fun HelpIntroCard(familyName: String?) {
    val colors = MaterialTheme.colorScheme
    ShareCard {
        Row(
            Modifier.fillMaxWidth().padding(AppSpacing.regular),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            AppIconBadge(Lucide.HandHelping, size = 48.dp, highlighted = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.help_ask_family, familyName ?: stringResource(R.string.help_your_family)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.help_sent_as_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = AppSpacing.medium, end = AppSpacing.medium, bottom = AppSpacing.medium),
            shape = AppShapes.small,
            color = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
        ) {
            IconText(Lucide.ShieldAlert, HELP_DISCLAIMER.resolve())
        }
    }
}

@Composable
private fun HelpMessageSection(text: String, editable: Boolean, onText: (String) -> Unit) {
    val length = text.trim().length
    Column {
        SectionLabel(
            stringResource(R.string.help_message),
            trailing = stringResource(R.string.help_character_count, length, MESSAGE_MAX_LENGTH),
        )
        ShareCard {
            AppTextField(
                value = text,
                onValueChange = onText,
                placeholder = stringResource(R.string.help_message_placeholder),
                enabled = editable,
                minLines = 4,
                singleLine = false,
                modifier = Modifier.fillMaxWidth().padding(AppSpacing.medium).testTag("help-message"),
                error = if (length > MESSAGE_MAX_LENGTH) pluralStringResource(R.plurals.help_message_too_long, MESSAGE_MAX_LENGTH, MESSAGE_MAX_LENGTH) else null,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpLocationCard(
    state: HelpUiState.Ready,
    editable: Boolean,
    onLocation: () -> Unit,
    onRemoveLocation: () -> Unit,
    locationName: String?,
    locationMap: @Composable (LocationSnapshotDto) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val location = state.location
    val requested = location != null || state.locating || state.locationError != null
    ShareCard(Modifier.animateContentSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = requested, enabled = editable, role = Role.Switch) { if (it) onLocation() else onRemoveLocation() }
                .padding(AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            AppIconBadge(Lucide.MapPin, highlighted = location != null)
            Column(Modifier.weight(1f)) {
                Text(
                    if (location == null) stringResource(R.string.help_attach_current_location) else locationName ?: stringResource(R.string.help_location_attached),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (state.locating) stringResource(R.string.help_getting_location) else stringResource(R.string.help_snapshot_not_live),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(checked = requested, onCheckedChange = null, enabled = editable)
        }
        if (location != null) {
            Column(Modifier.padding(start = AppSpacing.medium, end = AppSpacing.medium, bottom = AppSpacing.medium)) {
                locationMap(location)
                Row(Modifier.padding(start = AppSpacing.tiny, top = AppSpacing.tiny), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${location.capturedLabel().resolve()}\n${location.accuracyLabel().resolve()}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    AppIconButton(onClick = onLocation, size = AppButtonSize.Small, enabled = editable) {
                        Icon(Lucide.RefreshCw, contentDescription = stringResource(R.string.help_update_location))
                    }
                }
            }
        }
        state.locationError?.let { error ->
            Column(
                Modifier.padding(start = AppSpacing.medium, end = AppSpacing.medium, bottom = AppSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                Text(
                    error.resolve(),
                    modifier = Modifier.padding(horizontal = AppSpacing.tiny).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    AppButton(
                        stringResource(R.string.help_retry_location),
                        onLocation,
                        style = AppButtonStyle.Secondary,
                        size = AppButtonSize.Small,
                        enabled = editable && !state.locating,
                    )
                    AppButton(
                        stringResource(R.string.help_send_without_location),
                        onRemoveLocation,
                        style = AppButtonStyle.Outlined,
                        size = AppButtonSize.Small,
                        enabled = editable,
                    )
                }
            }
        }
    }
}

@Composable
private fun HelpRequestCard(
    request: HelpRequest,
    placeName: @Composable (LocationSnapshotDto) -> String?,
    unconfirmed: Boolean = false,
    retryEnabled: Boolean = false,
    onRetry: ((String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val failed = request.delivery == HelpDelivery.FAILED
    val (icon, label, detail) = when {
        unconfirmed -> Triple(Lucide.CircleAlert, UiText(R.string.help_not_confirmed), UiText(R.string.help_unconfirmed_detail))
        request.delivery == HelpDelivery.WAITING -> Triple(Lucide.Clock, UiText(R.string.help_waiting_to_send), UiText(R.string.help_waiting_detail))
        request.delivery == HelpDelivery.STORED -> Triple(Lucide.Check, UiText(R.string.help_stored_on_server), UiText(R.string.help_stored_detail))
        else -> Triple(Lucide.CircleAlert, UiText(R.string.help_not_sent), UiText(R.string.help_not_sent_detail))
    }
    ShareCard {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            Surface(
                shape = AppShapes.pill,
                color = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
                contentColor = if (failed) colors.onErrorContainer else colors.onSurfaceVariant,
            ) {
                Row(
                    Modifier.padding(horizontal = AppSpacing.small, vertical = AppSpacing.tiny),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                    Text(label.resolve(), style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(request.text, style = MaterialTheme.typography.bodyLarge)
            request.location?.let { location ->
                LocationSnapshotRow(location, placeName(location))
            }
            Text(
                detail.resolve(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (failed && onRetry != null) {
                AppButton(
                    stringResource(R.string.help_retry_request),
                    { onRetry(request.clientMessageId) },
                    style = AppButtonStyle.Secondary,
                    size = AppButtonSize.Small,
                    enabled = retryEnabled,
                    leadingIcon = { Icon(Lucide.RotateCw, contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun IconText(icon: ImageVector, text: String) {
    Row(Modifier.padding(AppSpacing.medium), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
    }
}

/** Falls back to coordinates: what is about to be sent must never be left unsaid. */
@Composable
private fun locationDescription(location: LocationSnapshotDto, placeName: String?): UiText =
    UiText(R.string.help_location_description, placeName ?: location.coordinatesLabel(), location.accuracyLabel(), location.capturedLabel())

private val previewReady = HelpUiState.Ready(MyFamily("family", "Family", FamilyRole.MEMBER))
private val previewLocation = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")

@Composable
private fun HelpPreview(state: HelpUiState) {
    FamilyConnectTheme {
        HelpContent(state, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, placeName = { "Nguyen Hue, Ben Nghe, District 1" })
    }
}

@Preview(showBackground = true)
@Composable
private fun HelpEmptyPreview() = HelpPreview(previewReady)

@Preview(showBackground = true, heightDp = 1200)
@Composable
private fun HelpFilledPreview() = HelpPreview(
    previewReady.copy(
        text = "Please call me",
        location = previewLocation,
        notice = UiText(R.string.help_failed_notice),
        noticeFailed = true,
        requests = listOf(
            HelpRequest("1", "Please pick me up", previewLocation, HelpDelivery.FAILED),
            HelpRequest("2", "Please call me", null, HelpDelivery.WAITING),
            HelpRequest("3", "I need a ride home", null, HelpDelivery.STORED),
        ),
    ),
)

@Preview(showBackground = true)
@Composable
private fun HelpLocationErrorPreview() = HelpPreview(previewReady.copy(locationError = UiText(R.string.help_location_unavailable)))

@Preview(showBackground = true)
@Composable
private fun HelpNoFamilyPreview() = HelpPreview(HelpUiState.NoFamily)
