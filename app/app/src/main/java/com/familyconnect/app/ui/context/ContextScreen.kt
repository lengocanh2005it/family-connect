package com.familyconnect.app.ui.context

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.BatteryMedium
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.CloudUpload
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.MapPinned
import com.composables.icons.lucide.Radio
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Settings as SettingsIcon
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.WifiOff
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import com.familyconnect.app.core.location.AcquisitionConfig
import com.familyconnect.app.core.location.AcquisitionPlan
import com.familyconnect.app.core.location.AcquisitionReason
import com.familyconnect.app.core.location.EventReason
import com.familyconnect.app.core.location.MovementReason
import com.familyconnect.app.core.location.MovementState
import com.familyconnect.app.core.location.MovementStatus
import com.familyconnect.app.core.location.SendStats
import com.familyconnect.app.core.location.UpdateDecision
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.familymap.FreshnessBadge
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ContextScreen(vm: ContextViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val readErrorText = stringResource(R.string.context_read_error)
    val retryText = stringResource(R.string.context_retry)
    val refreshText = stringResource(R.string.context_refresh)
    val copyLogText = stringResource(R.string.context_copy_log)
    val logCopiedText = stringResource(R.string.context_log_copied)
    val toast = rememberAppToastState()
    val error = state as? ContextUiState.Error
    val content = state as? ContextUiState.Content ?: error?.previous
    val reading = content?.snapshot?.reading
    var latency by remember(content?.snapshot?.share?.shortId) { mutableStateOf(emptyList<SampleLatency>()) }
    LaunchedEffect(reading?.capturedAt, reading?.receivedAt) {
        val capturedAt = reading?.capturedAt ?: return@LaunchedEffect
        val receivedAt = reading.receivedAt ?: return@LaunchedEffect
        if (latency.any { it.receivedAt == receivedAt }) return@LaunchedEffect
        withFrameNanos { }
        latency = (listOf(SampleLatency(capturedAt, receivedAt, Instant.now())) + latency).take(3)
    }
    LaunchedEffect(error, readErrorText, retryText) {
        toast.dismiss()
        if (error != null) toast.show(readErrorText, AppToastType.Error,
            duration = AppToastDuration.Indefinite, action = AppToastAction(retryText, vm::refresh))
    }
    AppToastContainer(state = toast) {
        AppScreenLayout(stringResource(R.string.context_title), onBack, actions = {
            AppIconButton(onClick = vm::refresh) { Icon(Lucide.RefreshCw, contentDescription = refreshText, Modifier.size(20.dp)) }
        }) {
            if (state == ContextUiState.Empty) item { EmptyState() }
            content?.let { data ->
                item { SharingSummary(data) }
                item { DeviceSection(data) }
                item { ServerSection(data, latency) }
                item { SyncSection(data) }
                item {
                    PermissionsSection(data) {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }
                }
                item {
                    AppButton(
                        copyLogText,
                        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.small),
                        style = AppButtonStyle.Outlined,
                        leadingIcon = { Icon(Lucide.Copy, null) },
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                                ClipData.newPlainText("Context log", data.logJson(latency)),
                            )
                            toast.show(logCopiedText)
                        },
                    )
                }
            }
            if (error != null && content == null) item { AppButton(stringResource(R.string.context_refresh), onClick = vm::refresh, modifier = Modifier.fillMaxWidth()) }
        }
        AppLoadingOverlay(state is ContextUiState.Loading)
    }
}

@Composable
private fun EmptyState() {
    ShareCard {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.large), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Lucide.Radio, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.context_no_status), Modifier.padding(top = AppSpacing.medium), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.context_empty_explanation),
                Modifier.padding(top = AppSpacing.tiny),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SharingSummary(data: ContextUiState.Content) {
    val share = data.snapshot.share
    val applied = share?.applied
    val event = share?.event
    ShareCard {
        Column(Modifier.padding(AppSpacing.regular)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (data.shareStatus == "ACTIVE") LiveGreen else MaterialTheme.colorScheme.outline)
                Text(
                    data.statusLabel().resolve(),
                    Modifier.padding(start = AppSpacing.small).weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                data.remainingSeconds?.takeIf { data.shareStatus == "ACTIVE" }?.let {
                    Text(
                        stringResource(R.string.context_remaining_left, formatRemaining(it).resolve()),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (event != null) {
                Text(
                    stringResource(R.string.context_when_you_move),
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.context_or_at_least_every, event.config.maxWaitMs / 1000),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.context_latest_check, event.latest.reason.latestCheckText(share.publishError != null).resolve()),
                    Modifier.padding(top = AppSpacing.small),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (applied != null) {
                Text(
                    stringResource(R.string.context_every_seconds, applied.interval.seconds),
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(applied.reasonText().resolve(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    stringResource(if (share == null) R.string.context_sharing_off_title else R.string.context_no_updates_scheduled),
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(if (share == null) R.string.context_sharing_off_explanation else R.string.context_session_ending),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        share?.sends?.let { stats ->
            HorizontalDivider(color = DividerColor())
            SendComparison(stats)
        }
    }
}

@Composable
private fun SendComparison(stats: SendStats) {
    Column(Modifier.padding(AppSpacing.regular)) {
        Row {
            Stat(
                "${stats.sends}",
                pluralStringResource(R.plurals.context_updates_sent, stats.sends, stats.sends),
                Modifier.weight(1f),
            )
            Stat("${stats.baseline}", stringResource(R.string.context_fixed_30_seconds), Modifier.weight(1f))
        }
        val fraction = if (stats.baseline == 0) 0f else (stats.sends.toFloat() / stats.baseline).coerceIn(0f, 1f)
        Box(
            Modifier
                .padding(top = AppSpacing.medium)
                .fillMaxWidth()
                .height(6.dp)
                .clip(AppShapes.pill)
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(AppShapes.pill).background(MaterialTheme.colorScheme.secondary))
        }
        Text(
            stats.comparisonText().resolve(),
            Modifier.padding(top = AppSpacing.small),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DeviceSection(data: ContextUiState.Content) {
    val device = data.snapshot.updateContext
    val locale = LocalConfiguration.current.locales[0]
    Section(stringResource(R.string.context_device)) {
        InfoRow(
            Lucide.Crosshair, stringResource(R.string.context_gps_accuracy),
            device.accuracyM?.let { stringResource(R.string.context_accuracy_value, it.roundToInt()) } ?: "—",
            valueColor = if (data.accuracyLow) LowAmber else null,
            supporting = if (data.accuracyLow) stringResource(R.string.context_low_accuracy) else null,
        )
        RowDivider()
        InfoRow(
            Lucide.Gauge,
            stringResource(R.string.context_speed),
            device.speedMps?.let { stringResource(R.string.context_speed_value, String.format(locale, "%.1f", it)) } ?: "—",
        )
        RowDivider()
        InfoRow(
            Lucide.Activity, stringResource(R.string.context_movement_estimated), data.snapshot.movement.valueText()?.resolve() ?: "—",
            supporting = data.snapshot.movement.reasonText()?.let { reason ->
                val age = data.snapshot.movementAgeSeconds?.let { formatSecondsAgo(it).resolve() }
                if (age != null) stringResource(R.string.context_reason_with_age, reason.resolve(), age) else reason.resolve()
            },
        )
        RowDivider()
        data.acquisition?.let { status ->
            InfoRow(
                Lucide.Timer, stringResource(R.string.context_location_checks), status.plan.valueText(data.snapshot.nextProbeSeconds).resolve(),
                supporting = status.plan.reason.text().resolve(),
            )
            RowDivider()
            val event = data.snapshot.share?.event
            val tried = pluralStringResource(R.plurals.context_sends_tried, event?.sendsTried ?: 0, event?.sendsTried ?: 0)
            val confirmed = pluralStringResource(R.plurals.context_sends_confirmed, event?.sendsConfirmed ?: 0, event?.sendsConfirmed ?: 0)
            InfoRow(
                Lucide.Radio, stringResource(R.string.context_this_share),
                stringResource(R.string.context_observation_counts, status.received, status.usable),
                supporting = event?.let { stringResource(R.string.context_send_counts, tried, confirmed) },
            )
            RowDivider()
        }
        InfoRow(
            Lucide.Clock,
            stringResource(R.string.context_last_fix),
            data.fixAgeSeconds?.let { formatSecondsAgo(it).resolve() } ?: stringResource(R.string.context_no_fix),
        )
        RowDivider()
        InfoRow(
            Lucide.BatteryMedium,
            stringResource(R.string.context_battery),
            device.batteryPct?.let { stringResource(R.string.context_battery_value, it) } ?: "—",
        )
        data.recommended?.takeIf { data.snapshot.share?.event == null }?.let {
            RowDivider()
            InfoRow(
                Lucide.Timer,
                stringResource(R.string.context_device_suggests),
                stringResource(R.string.context_every_seconds, it.interval.seconds),
                supporting = it.reasonText().resolve(),
            )
        }
    }
}

@Composable
private fun ServerSection(data: ContextUiState.Content, latency: List<SampleLatency>) {
    val freshness = data.snapshot.reading?.freshness?.let { value -> Freshness.entries.firstOrNull { it.name == value } }
    Section(stringResource(R.string.context_server)) {
        InfoRow(Lucide.Activity, stringResource(R.string.context_freshness)) {
            if (freshness != null) FreshnessBadge(freshness) else ValueText("—")
        }
        RowDivider()
        InfoRow(
            Lucide.Send, stringResource(R.string.context_last_update_sent),
            data.snapshot.share?.lastSentAt?.let(::formatClock) ?: stringResource(R.string.context_not_yet),
            supporting = data.snapshot.share?.event?.lastSendReason?.sentReasonText()?.resolve(),
        )
        if (latency.isEmpty()) {
            RowDivider()
            InfoRow(Lucide.Hourglass, stringResource(R.string.context_latency), stringResource(R.string.context_no_samples))
        }
        latency.forEach { sample ->
            RowDivider()
            InfoRow(
                Lucide.Hourglass,
                stringResource(R.string.context_gps_to_server),
                stringResource(R.string.context_latency_value, sample.captureToReceiveMs),
                supporting = if (sample.receiveToRenderMs > 0) {
                    stringResource(R.string.context_received_on_screen, formatClock(sample.receivedAt), sample.receiveToRenderMs)
                } else {
                    stringResource(R.string.context_received_at, formatClock(sample.receivedAt))
                },
            )
        }
    }
    Footnote(stringResource(R.string.context_latency_footnote))
}

@Composable
private fun SyncSection(data: ContextUiState.Content) {
    val online = data.snapshot.online
    Section(stringResource(R.string.context_sync)) {
        InfoRow(if (online) Lucide.Wifi else Lucide.WifiOff, stringResource(R.string.context_connection)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (online) LiveGreen else MaterialTheme.colorScheme.outline)
                ValueText(stringResource(if (online) R.string.context_online else R.string.context_offline), Modifier.padding(start = AppSpacing.small))
            }
        }
        RowDivider()
        val queued = pluralStringResource(R.plurals.context_queued_count, data.count(OutboxState.QUEUED), data.count(OutboxState.QUEUED))
        val sending = pluralStringResource(R.plurals.context_sending_count, data.count(OutboxState.SENDING), data.count(OutboxState.SENDING))
        val sent = pluralStringResource(R.plurals.context_sent_count, data.count(OutboxState.SENT), data.count(OutboxState.SENT))
        val failed = pluralStringResource(R.plurals.context_failed_count, data.count(OutboxState.FAILED), data.count(OutboxState.FAILED))
        InfoRow(
            Lucide.CloudUpload, stringResource(R.string.context_waiting_to_sync), "${data.pendingCount}",
            supporting = stringResource(R.string.context_sync_counts, queued, sending, sent, failed),
        )
        RowDivider()
        val lastSync = data.snapshot.lastSyncAt
        InfoRow(
            if (data.snapshot.lastSyncFailed) Lucide.CircleX else Lucide.CircleCheck,
            stringResource(R.string.context_last_sync),
            lastSync?.let {
                stringResource(
                    R.string.context_last_sync_value,
                    stringResource(if (data.snapshot.lastSyncFailed) R.string.context_sync_failed else R.string.context_sync_sent),
                    formatClock(it),
                )
            } ?: stringResource(R.string.context_not_yet),
            valueColor = if (data.snapshot.lastSyncFailed) MaterialTheme.colorScheme.error else null,
        )
    }
}

@Composable
private fun PermissionsSection(data: ContextUiState.Content, onOpenSettings: () -> Unit) {
    Section(stringResource(R.string.context_permissions)) {
        InfoRow(Lucide.MapPin, stringResource(R.string.context_location_while_in_use), when (data.snapshot.foreground) {
            LocationPermission.PRECISE -> stringResource(R.string.context_precise)
            LocationPermission.APPROXIMATE -> stringResource(R.string.context_approximate)
            LocationPermission.DENIED -> stringResource(R.string.context_not_allowed)
        })
        RowDivider()
        InfoRow(Lucide.MapPinned, stringResource(R.string.context_background_location), grantedLabel(data.snapshot.background).resolve())
        RowDivider()
        InfoRow(Lucide.Bell, stringResource(R.string.context_notifications), grantedLabel(data.snapshot.notifications).resolve())
        if (data.missingPermissions) {
            RowDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSettings)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.SettingsIcon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.context_open_app_settings), Modifier.weight(1f).padding(start = AppSpacing.medium), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Icon(Lucide.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (data.missingPermissions) Footnote(
        stringResource(
            when {
                data.snapshot.foreground == LocationPermission.DENIED -> R.string.context_allow_location_footnote
                BuildConfig.BACKGROUND_SHARING -> R.string.context_background_updates_footnote
                else -> R.string.context_foreground_updates_footnote
            },
        ),
    )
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
    value: String,
    valueColor: Color? = null,
    supporting: String? = null,
) {
    InfoRow(icon, label, supporting) { ValueText(value, color = valueColor) }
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
        Column(Modifier.weight(1f).padding(start = AppSpacing.medium, end = AppSpacing.medium)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
private fun ValueText(value: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        value,
        modifier,
        style = MaterialTheme.typography.bodyLarge,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = AppSpacing.regular + 20.dp + AppSpacing.medium), color = DividerColor())
}

@Composable
private fun DividerColor() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.size(AppSpacing.small).background(color, AppShapes.pill))
}

@Composable
private fun Footnote(text: String) {
    Text(
        text,
        Modifier.padding(start = AppSpacing.tiny, end = AppSpacing.tiny, top = AppSpacing.small),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val LiveGreen = Color(0xFF2E9E5B)
private val LowAmber = Color(0xFF7A5300)

private val ClockFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun formatClock(instant: Instant): String = ClockFormat.format(instant.atZone(ZoneId.systemDefault()))

private fun formatRemaining(seconds: Long): UiText =
    if (seconds >= 60) UiText.plural(R.plurals.context_remaining_minutes, ((seconds + 59) / 60).toInt(), ((seconds + 59) / 60).toInt())
    else UiText(R.string.context_remaining_seconds, seconds.toInt())

private fun formatSecondsAgo(seconds: Long): UiText = when {
    seconds < 5 -> UiText(R.string.context_just_now)
    seconds < 60 -> UiText.plural(R.plurals.context_seconds_ago, seconds.toInt(), seconds.toInt())
    else -> UiText.plural(R.plurals.context_minutes_ago, (seconds / 60).toInt(), (seconds / 60).toInt())
}

private fun grantedLabel(granted: Boolean) = UiText(if (granted) R.string.context_allowed else R.string.context_not_allowed)

private fun ContextUiState.Content.statusLabel(): UiText = when (shareStatus) {
    "ACTIVE" -> snapshot.share?.shortId?.let { UiText(R.string.context_sharing_id, it) } ?: UiText(R.string.context_sharing)
    "STOPPING" -> UiText(R.string.context_stopping)
    "EXPIRED" -> UiText(R.string.context_expired)
    else -> UiText(R.string.context_not_sharing)
}

private fun UpdateDecision.reasonText(): UiText = when (reason) {
    "MOVING" -> UiText(R.string.context_reason_moving_high)
    "STATIONARY" -> UiText(R.string.context_reason_moving_low)
    "LOW_BATTERY" -> UiText(R.string.context_reason_low_battery)
    "POOR_ACCURACY_FALLBACK" -> UiText(R.string.context_reason_poor_accuracy)
    else -> UiText(R.string.context_reason_default_interval)
}

private fun EventReason.latestCheckText(publishFailed: Boolean): UiText = when (this) {
    EventReason.MIN_SPACING -> UiText(if (publishFailed) R.string.context_check_waiting_retry else R.string.context_check_sent_waiting)
    EventReason.NO_CHANGE -> UiText(R.string.context_check_no_change)
    EventReason.POOR_ACCURACY -> UiText(R.string.context_check_accuracy_low)
    EventReason.OUTLIER -> UiText(R.string.context_check_outlier)
    EventReason.LOW_BATTERY -> UiText(R.string.context_check_battery_slow)
    EventReason.INVALID_FIX -> UiText(R.string.context_check_invalid_fix)
    EventReason.RETRY -> UiText(R.string.context_check_retry)
    EventReason.FIRST_FIX -> UiText(R.string.context_check_first_fix)
    EventReason.MAX_WAIT -> UiText(R.string.context_check_max_wait)
    EventReason.STARTED_MOVING -> UiText(R.string.context_check_started_moving)
    EventReason.STOPPED_MOVING -> UiText(R.string.context_check_stopped_moving)
    EventReason.TURNED -> UiText(R.string.context_check_turned)
    EventReason.MOVED -> UiText(R.string.context_check_moved)
}

private fun EventReason.sentReasonText(): UiText =
    if (this == EventReason.RETRY) UiText(R.string.context_check_fewer_status) else latestCheckText(publishFailed = false)

internal fun AcquisitionPlan.valueText(nextProbeSeconds: Long?): UiText = when {
    intervalMs != null -> UiText(R.string.context_every_seconds, (intervalMs / 1000).toInt())
    nextProbeSeconds != null -> UiText(R.string.context_paused_next, nextProbeSeconds.toInt())
    else -> UiText(R.string.context_paused)
}

private fun AcquisitionReason.text(): UiText = when (this) {
    AcquisitionReason.STARTED -> UiText(R.string.context_acquisition_started)
    AcquisitionReason.STATE_LOST -> UiText(R.string.context_acquisition_state_lost)
    AcquisitionReason.POSSIBLE_START -> UiText(R.string.context_acquisition_possible_start)
    AcquisitionReason.POSSIBLE_STOP -> UiText(R.string.context_acquisition_possible_stop)
    AcquisitionReason.PROBE_MISSED -> UiText(R.string.context_acquisition_probe_missed)
    AcquisitionReason.UNSETTLED -> UiText(R.string.context_acquisition_unsettled)
    AcquisitionReason.SEND_PENDING -> UiText(R.string.context_acquisition_send_pending)
    AcquisitionReason.MOVING -> UiText(R.string.context_acquisition_moving)
    AcquisitionReason.STATIONARY -> UiText(R.string.context_acquisition_stationary)
    AcquisitionReason.PROBE_DUE -> UiText(R.string.context_acquisition_probe_due)
    AcquisitionReason.LOW_BATTERY -> UiText(R.string.context_acquisition_low_battery)
}

/** Requested, delivered and sent, kept apart; no coordinates. */
internal fun ContextUiState.Content.acquisitionLog(): Map<String, Any?> {
    val status = acquisition
    val event = snapshot.share?.event.takeIf { status != null }
    return mapOf(
        "acquisitionMode" to status?.plan?.mode?.name,
        "acquisitionReason" to status?.plan?.reason?.name,
        "acquisitionIntervalSeconds" to status?.plan?.intervalMs?.div(1000),
        "acquisitionNextProbeSeconds" to snapshot.nextProbeSeconds.takeIf { status != null },
        "acquisitionCadenceChanges" to status?.cadenceChanges,
        "observationsReceived" to status?.received,
        "observationsUsable" to status?.usable,
        "sendsTried" to event?.sendsTried,
        "sendsConfirmed" to event?.sendsConfirmed,
    )
}

internal fun AcquisitionConfig.logParameters(): Map<String, Any> = mapOf(
    "checkingMs" to checkingMs,
    "checkLimitMs" to checkLimitMs,
    "checkEvidenceMs" to checkEvidenceMs,
    "movingMs" to movingMs,
    "defaultMs" to defaultMs,
    "settleMs" to settleMs,
    "pauseMs" to pauseMs,
    "probeTimeoutMs" to probeTimeoutMs,
    "gapMarginMs" to gapMarginMs,
    "minGapMs" to minGapMs,
    "speedHintMps" to speedHintMps,
    "movedM" to movedM,
    "lowBatteryPct" to lowBatteryPct,
)

private fun MovementStatus.valueText(): UiText? = when (this) {
    MovementStatus.NotSharing -> null
    MovementStatus.PreciseLocationNeeded -> UiText(R.string.context_unknown)
    is MovementStatus.Reading -> when (state) {
        MovementState.MOVING -> UiText(R.string.context_movement_moving)
        MovementState.STATIONARY -> UiText(R.string.context_movement_stationary)
        MovementState.UNKNOWN -> UiText(R.string.context_unknown)
    }
}

private fun MovementStatus.reasonText(): UiText? = when (this) {
    MovementStatus.NotSharing -> null
    MovementStatus.PreciseLocationNeeded -> UiText(R.string.context_needs_precise)
    is MovementStatus.Reading -> when (reason) {
        MovementReason.NOT_ENOUGH_EVIDENCE -> UiText(R.string.context_not_enough_data)
        MovementReason.SPEED_ABOVE_ENTER -> UiText(R.string.context_gps_speed_moving)
        MovementReason.SPEED_BELOW_EXIT -> UiText(R.string.context_gps_speed_still)
        MovementReason.GAP -> UiText(R.string.context_no_recent_fix)
        MovementReason.OUTLIERS -> UiText(R.string.context_gps_positions_jumped)
    }
}

private fun SendStats.comparisonText(): UiText = when {
    baseline > sends -> {
        val percent = ((baseline - sends) * 100f / baseline).roundToInt()
        UiText.plural(R.plurals.context_comparison_fewer_updates, percent, percent)
    }
    sends > baseline -> UiText.plural(R.plurals.context_comparison_more_updates, sends - baseline, sends - baseline)
    else -> UiText(R.string.context_comparison_same)
}

private data class SampleLatency(val capturedAt: Instant, val receivedAt: Instant, val renderedAt: Instant) {
    val captureToReceiveMs get() = Duration.between(capturedAt, receivedAt).toMillis()
    val receiveToRenderMs get() = Duration.between(receivedAt, renderedAt).toMillis()
}

private fun ContextUiState.Content.logJson(latency: List<SampleLatency>): String {
    val event = snapshot.share?.event
    return JSONObject(mapOf(
        "shareStatus" to shareStatus, "shareId" to snapshot.share?.shortId, "remainingSeconds" to remainingSeconds,
        "lastSentAt" to snapshot.share?.lastSentAt?.toString(), "accuracyM" to snapshot.updateContext.accuracyM,
        "accuracyLow" to accuracyLow, "speedMps" to snapshot.updateContext.speedMps, "fixAgeSeconds" to fixAgeSeconds,
        "batteryPct" to snapshot.updateContext.batteryPct,
        "appliedSeconds" to if (event == null) snapshot.share?.applied?.interval?.seconds else null,
        "appliedReason" to if (event == null) snapshot.share?.applied?.reason else null,
        "updatePolicy" to if (event == null) "interval" else "event",
        "eventAction" to event?.latest?.action?.name,
        "eventReason" to event?.latest?.reason?.name,
        "eventHoldsSinceSend" to event?.holdsSinceSend,
        "eventLastSendReason" to event?.lastSendReason?.name,
        "eventParameters" to event?.let {
            JSONObject(mapOf(
                "minSpacingMs" to it.config.minSpacingMs,
                "movedSpacingMs" to it.config.movedSpacingMs,
                "failureSpacingMs" to it.config.failureSpacingMs,
                "timingToleranceMs" to it.config.timingToleranceMs,
                "maxWaitMs" to it.config.maxWaitMs,
                "retryMaxAgeMs" to it.config.retryMaxAgeMs,
                "firstFixAccuracyM" to it.config.firstFixAccuracyM,
                "eventAccuracyM" to it.config.eventAccuracyM,
                "movedM" to it.config.movedM,
                "turnDeg" to it.config.turnDeg,
                "lowBatteryPct" to it.config.lowBatteryPct,
            ))
        },
        "sends" to snapshot.share?.sends?.sends,
        "baselineSends" to snapshot.share?.sends?.baseline, "recommendedSeconds" to recommended?.interval?.seconds,
        "recommendedReason" to recommended?.reason, "online" to snapshot.online, "pendingCount" to pendingCount,
        "outbox" to JSONObject(OutboxState.entries.associate { it.name to count(it) }),
        "lastSyncAt" to snapshot.lastSyncAt?.toString(),
        "lastSyncFailed" to snapshot.lastSyncFailed, "foreground" to snapshot.foreground.name,
        "background" to snapshot.background, "notifications" to snapshot.notifications,
        "serverFreshness" to (snapshot.reading?.freshness ?: JSONObject.NULL),
        "movementState" to snapshot.movement.logState(),
        "movementReason" to snapshot.movement.logReason(),
        "movementObservationAgeSeconds" to snapshot.movementAgeSeconds,
        "acquisitionParameters" to acquisition?.let { JSONObject(it.config.logParameters()) },
        "sampleLatency" to JSONArray(latency.map { JSONObject(mapOf(
            "receivedAt" to it.receivedAt.toString(), "captureToReceiveMs" to it.captureToReceiveMs,
            "receiveToRenderMs" to it.receiveToRenderMs,
        )) }),
    ) + acquisitionLog()).toString()
}

private fun MovementStatus.logState(): String? = when (this) {
    MovementStatus.NotSharing -> null
    MovementStatus.PreciseLocationNeeded -> MovementState.UNKNOWN.name
    is MovementStatus.Reading -> state.name
}

private fun MovementStatus.logReason(): String? = when (this) {
    MovementStatus.NotSharing -> null
    MovementStatus.PreciseLocationNeeded -> "PRECISE_LOCATION_NEEDED"
    is MovementStatus.Reading -> reason.name
}
