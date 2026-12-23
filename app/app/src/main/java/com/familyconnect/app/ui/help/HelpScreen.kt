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
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import com.familyconnect.app.ui.moments.capture.components.CaptureMiniMap
import com.familyconnect.app.ui.moments.capture.components.rememberPlaceName
import com.familyconnect.app.ui.moments.capture.components.toFix

internal const val HELP_DISCLAIMER = "Instant delivery is not guaranteed. Help sends a message to your family and does not replace emergency services."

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
        title = "Ask for help",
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
                    title = "You're not in a family yet",
                    body = "Create or join a family before asking for help.",
                    action = "Family management",
                    onAction = onFamilies,
                )
            }
            HelpUiState.LoadError -> item {
                AppEmptyState(
                    icon = Lucide.WifiOff,
                    title = "Couldn't load your family",
                    body = "Connect once to load it, then Help can queue messages offline.",
                    action = "Retry loading family",
                    onAction = onLoad,
                )
            }
            is HelpUiState.Ready -> {
                val editable = !state.sending && !state.confirming && state.retryRequest == null
                state.retryRequest?.let { request ->
                    item {
                        Column {
                            SectionLabel("Unconfirmed request")
                            HelpRequestCard(request, placeName, unconfirmed = true)
                        }
                    }
                }
                item { HelpMessageSection(state.text, editable, onText) }
                item {
                    Column {
                        SectionLabel("Location", trailing = "Optional")
                        HelpLocationCard(state, editable, onLocation, onRemoveLocation, locationName, locationMap)
                    }
                }
                item {
                    AppActionCard(
                        icon = Lucide.MessageCircle,
                        title = "Open family chat",
                        subtitle = "Help requests and replies appear there",
                        onClick = { onChat(state.family.id) },
                    )
                }
                if (state.requests.isNotEmpty()) {
                    item {
                        Column(Modifier.padding(top = AppSpacing.small)) {
                            SectionLabel("Requests on this phone")
                            Text(
                                "Stored requests stay here for up to 24 hours. Chat keeps the message history.",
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
            title = "Send help request?",
            text = "To active members of ${ready.family.name}\n\n“${ready.text.trim()}”\n\n" +
                (ready.location?.let { locationDescription(it, locationName) } ?: "No location attached.") + "\n\n$HELP_DISCLAIMER",
            confirmText = "Confirm and send",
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
            text = if (retry == null) "Review help request" else "Retry help request",
            onClick = { if (retry == null) onReview() else onRetry(retry.clientMessageId) },
            modifier = Modifier.fillMaxWidth(),
            size = AppButtonSize.Large,
            enabled = retry != null || state.canReview,
            isLoading = state.sending,
        )
    }
}

@Composable
private fun HelpNotice(text: String, failed: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = AppShapes.small,
        color = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
        contentColor = if (failed) colors.onErrorContainer else colors.onSurface,
    ) {
        IconText(if (failed) Lucide.CircleAlert else Lucide.Info, text)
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
                    "Ask ${familyName ?: "your family"} for help",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Sent as a message in your family chat",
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
            IconText(Lucide.ShieldAlert, HELP_DISCLAIMER)
        }
    }
}

@Composable
private fun HelpMessageSection(text: String, editable: Boolean, onText: (String) -> Unit) {
    val length = text.trim().length
    Column {
        SectionLabel("Message", trailing = "$length/$MESSAGE_MAX_LENGTH")
        ShareCard {
            AppTextField(
                value = text,
                onValueChange = onText,
                placeholder = "What do you need help with?",
                enabled = editable,
                minLines = 4,
                singleLine = false,
                modifier = Modifier.fillMaxWidth().padding(AppSpacing.medium).testTag("help-message"),
                error = if (length > MESSAGE_MAX_LENGTH) "Keep the message to $MESSAGE_MAX_LENGTH characters." else null,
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
                    if (location == null) "Attach current location" else locationName ?: "Location attached",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (state.locating) "Getting current location…" else "One-time snapshot, not live sharing",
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
                        Icon(Lucide.RefreshCw, contentDescription = "Update location")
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
                    error,
                    modifier = Modifier.padding(horizontal = AppSpacing.tiny).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    AppButton(
                        "Retry location",
                        onLocation,
                        style = AppButtonStyle.Secondary,
                        size = AppButtonSize.Small,
                        enabled = editable && !state.locating,
                    )
                    AppButton(
                        "Send without location",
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
        unconfirmed -> Triple(Lucide.CircleAlert, "Not confirmed", "Retry sends this same request, so it is not duplicated.")
        request.delivery == HelpDelivery.WAITING -> Triple(Lucide.Clock, "Waiting to send", "Kept on this phone. Retries when connected.")
        request.delivery == HelpDelivery.STORED -> Triple(Lucide.Check, "Stored on server", "Receipt and reading are not confirmed.")
        else -> Triple(Lucide.CircleAlert, "Not sent", "Retry sends the original message and location.")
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
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(request.text, style = MaterialTheme.typography.bodyLarge)
            request.location?.let { location ->
                LocationSnapshotRow(location, placeName(location))
            }
            Text(
                detail,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (failed && onRetry != null) {
                AppButton(
                    "Retry help request",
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
private fun locationDescription(location: LocationSnapshotDto, placeName: String?): String =
    "Location: ${placeName ?: location.coordinatesLabel()} · ${location.accuracyLabel().resolve()}\n${location.capturedLabel().resolve()}"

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
        notice = "Not sent. Automatic retries stopped. Retry the same request from the list.",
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
private fun HelpLocationErrorPreview() = HelpPreview(previewReady.copy(locationError = "Couldn't get a current location."))

@Preview(showBackground = true)
@Composable
private fun HelpNoFamilyPreview() = HelpPreview(HelpUiState.NoFamily)
