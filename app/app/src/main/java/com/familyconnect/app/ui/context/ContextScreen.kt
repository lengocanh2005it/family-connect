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
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.familymap.FreshnessBadge
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ContextScreen(vm: ContextViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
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
    LaunchedEffect(error) {
        toast.dismiss()
        if (error != null) toast.show("Couldn't read the current status.", AppToastType.Error,
            duration = AppToastDuration.Indefinite, action = AppToastAction("Retry", vm::refresh))
    }
    AppToastContainer(state = toast) {
        AppScreenLayout("Context", onBack, actions = {
            AppIconButton(onClick = vm::refresh) { Icon(Lucide.RefreshCw, contentDescription = "Refresh", Modifier.size(20.dp)) }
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
                        "Copy log",
                        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.small),
                        style = AppButtonStyle.Outlined,
                        leadingIcon = { Icon(Lucide.Copy, null) },
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                                ClipData.newPlainText("Context log", data.logJson(latency)),
                            )
                            toast.show("Log copied")
                        },
                    )
                }
            }
            if (error != null && content == null) item { AppButton("Refresh", onClick = vm::refresh, modifier = Modifier.fillMaxWidth()) }
        }
        AppLoadingOverlay(state is ContextUiState.Loading)
    }
}

@Composable
private fun EmptyState() {
    ShareCard {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.large), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Lucide.Radio, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("No status yet", Modifier.padding(top = AppSpacing.medium), style = MaterialTheme.typography.titleMedium)
            Text(
                "Sign in and open the map to collect device and sharing status.",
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
                    data.statusLabel(),
                    Modifier.padding(start = AppSpacing.small).weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                data.remainingSeconds?.takeIf { data.shareStatus == "ACTIVE" }?.let {
                    Text("${formatRemaining(it)} left", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (event != null) {
                Text(
                    "When you move",
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "or at least every ${event.config.maxWaitMs / 1000} s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Latest check: ${event.latest.reason.latestCheckText(share.publishError != null)}",
                    Modifier.padding(top = AppSpacing.small),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (applied != null) {
                Text(
                    "Every ${applied.interval.seconds} s",
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(applied.reasonText(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    if (share == null) "Location sharing is off" else "No updates scheduled",
                    Modifier.padding(top = AppSpacing.medium),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (share == null) "Start sharing from the map to see how often your location is sent."
                    else "Updates stop while the session is ending.",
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
            Stat("${stats.sends}", if (stats.sends == 1) "update sent" else "updates sent", Modifier.weight(1f))
            Stat("${stats.baseline}", "with a fixed 30 s", Modifier.weight(1f))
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
            stats.comparisonText(),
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
    Section("Device") {
        InfoRow(
            Lucide.Crosshair, "GPS accuracy",
            device.accuracyM?.let { "${it.roundToInt()} m" } ?: "—",
            valueColor = if (data.accuracyLow) LowAmber else null,
            supporting = if (data.accuracyLow) "Low accuracy, updates won't speed up" else null,
        )
        RowDivider()
        InfoRow(Lucide.Gauge, "Speed", device.speedMps?.let { "%.1f m/s".format(Locale.ROOT, it) } ?: "—")
        RowDivider()
        InfoRow(
            Lucide.Activity, "Movement (estimated)", data.snapshot.movement.valueText(),
            supporting = data.snapshot.movement.reasonText()?.let { reason ->
                val age = data.snapshot.movementAgeSeconds?.let(::formatSecondsAgo)
                if (age != null) "$reason · $age" else reason
            },
        )
        RowDivider()
        data.acquisition?.let { status ->
            InfoRow(
                Lucide.Timer, "Location checks", status.plan.valueText(data.snapshot.nextProbeSeconds),
                supporting = status.plan.reason.text(),
            )
            RowDivider()
            InfoRow(
                Lucide.Radio, "This share", "${status.received} received · ${status.usable} usable",
                supporting = data.snapshot.share?.event?.let { "${it.sendsTried} sends tried · ${it.sendsConfirmed} confirmed" },
            )
            RowDivider()
        }
        InfoRow(Lucide.Clock, "Last fix", data.fixAgeSeconds?.let { formatSecondsAgo(it) } ?: "No fix yet")
        RowDivider()
        InfoRow(Lucide.BatteryMedium, "Battery", device.batteryPct?.let { "$it%" } ?: "—")
        data.recommended?.takeIf { data.snapshot.share?.event == null }?.let {
            RowDivider()
            InfoRow(Lucide.Timer, "Device suggests", "${it.interval.seconds} s", supporting = it.reasonText())
        }
    }
}

@Composable
private fun ServerSection(data: ContextUiState.Content, latency: List<SampleLatency>) {
    val freshness = data.snapshot.reading?.freshness?.let { value -> Freshness.entries.firstOrNull { it.name == value } }
    Section("Server") {
        InfoRow(Lucide.Activity, "Freshness") {
            if (freshness != null) FreshnessBadge(freshness) else ValueText("—")
        }
        RowDivider()
        InfoRow(
            Lucide.Send, "Last update sent",
            data.snapshot.share?.lastSentAt?.let(::formatClock) ?: "Not yet",
            supporting = data.snapshot.share?.event?.lastSendReason?.sentReasonText(),
        )
        if (latency.isEmpty()) {
            RowDivider()
            InfoRow(Lucide.Hourglass, "Latency", "No samples yet")
        }
        latency.forEach { sample ->
            RowDivider()
            InfoRow(
                Lucide.Hourglass,
                "GPS to server",
                "${sample.captureToReceiveMs} ms",
                supporting = "Received ${formatClock(sample.receivedAt)}" +
                    sample.receiveToRenderMs.takeIf { it > 0 }?.let { " · on screen ${it} ms later" }.orEmpty(),
            )
        }
    }
    Footnote("Latency uses both the device and the server clock, so small offsets are expected.")
}

@Composable
private fun SyncSection(data: ContextUiState.Content) {
    val online = data.snapshot.online
    Section("Sync") {
        InfoRow(if (online) Lucide.Wifi else Lucide.WifiOff, "Connection") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (online) LiveGreen else MaterialTheme.colorScheme.outline)
                ValueText(if (online) "Online" else "Offline", Modifier.padding(start = AppSpacing.small))
            }
        }
        RowDivider()
        InfoRow(
            Lucide.CloudUpload, "Waiting to sync", "${data.pendingCount}",
            supporting = "${data.count(OutboxState.QUEUED)} queued · ${data.count(OutboxState.SENDING)} sending · " +
                "${data.count(OutboxState.SENT)} sent · ${data.count(OutboxState.FAILED)} failed",
        )
        RowDivider()
        val lastSync = data.snapshot.lastSyncAt
        InfoRow(
            if (data.snapshot.lastSyncFailed) Lucide.CircleX else Lucide.CircleCheck,
            "Last sync",
            lastSync?.let { "${if (data.snapshot.lastSyncFailed) "Failed" else "Sent"} · ${formatClock(it)}" } ?: "Not yet",
            valueColor = if (data.snapshot.lastSyncFailed) MaterialTheme.colorScheme.error else null,
        )
    }
}

@Composable
private fun PermissionsSection(data: ContextUiState.Content, onOpenSettings: () -> Unit) {
    Section("Permissions") {
        InfoRow(Lucide.MapPin, "Location while in use", when (data.snapshot.foreground) {
            LocationPermission.PRECISE -> "Precise"
            LocationPermission.APPROXIMATE -> "Approximate"
            LocationPermission.DENIED -> "Not allowed"
        })
        RowDivider()
        InfoRow(Lucide.MapPinned, "Background location", grantedLabel(data.snapshot.background))
        RowDivider()
        InfoRow(Lucide.Bell, "Notifications", grantedLabel(data.snapshot.notifications))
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
                Text("Open app settings", Modifier.weight(1f).padding(start = AppSpacing.medium), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Icon(Lucide.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (data.missingPermissions) Footnote(
        if (data.snapshot.foreground == LocationPermission.DENIED) "Allow location while in use to send updates."
        else if (BuildConfig.BACKGROUND_SHARING) "Updates are sent only while Family Connect is open, unless you keep sharing in the background."
        else "Updates are sent only while Family Connect is open.",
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

private fun formatRemaining(seconds: Long): String =
    if (seconds >= 60) "${(seconds + 59) / 60} min" else "$seconds s"

private fun formatSecondsAgo(seconds: Long): String = when {
    seconds < 5 -> "Just now"
    seconds < 60 -> "$seconds s ago"
    else -> "${seconds / 60} min ago"
}

private fun grantedLabel(granted: Boolean) = if (granted) "Allowed" else "Not allowed"

private fun ContextUiState.Content.statusLabel(): String = when (shareStatus) {
    "ACTIVE" -> snapshot.share?.shortId?.let { "Sharing · $it" } ?: "Sharing"
    "STOPPING" -> "Stopping"
    "EXPIRED" -> "Expired"
    else -> "Not sharing"
}

private fun UpdateDecision.reasonText(): String = when (reason) {
    "MOVING" -> "Last GPS speed was high"
    "STATIONARY" -> "Last GPS speed was low"
    "LOW_BATTERY" -> "Battery is below 15%"
    "POOR_ACCURACY_FALLBACK" -> "GPS accuracy is low"
    else -> "Default interval"
}

private fun EventReason.latestCheckText(publishFailed: Boolean): String = when (this) {
    EventReason.MIN_SPACING -> if (publishFailed) "Waiting a moment before the next try" else "Sent a moment ago, waiting"
    EventReason.NO_CHANGE -> "Nothing significant changed"
    EventReason.POOR_ACCURACY -> "GPS accuracy is too low"
    EventReason.OUTLIER -> "GPS position jumped, ignored"
    EventReason.LOW_BATTERY -> "Battery is below 15%, sending less"
    EventReason.INVALID_FIX -> "GPS gave no usable position"
    EventReason.RETRY -> "Sending the last position again"
    EventReason.FIRST_FIX -> "First position"
    EventReason.MAX_WAIT -> "Longest wait reached"
    EventReason.STARTED_MOVING -> "You started moving"
    EventReason.STOPPED_MOVING -> "You stopped"
    EventReason.TURNED -> "You changed direction"
    EventReason.MOVED -> "You moved away from the last sent position"
}

private fun EventReason.sentReasonText(): String =
    if (this == EventReason.RETRY) "Sent the last position again" else latestCheckText(publishFailed = false)

internal fun AcquisitionPlan.valueText(nextProbeSeconds: Long?): String = when {
    intervalMs != null -> "Every ${intervalMs / 1000} s"
    nextProbeSeconds != null -> "Paused, next in $nextProbeSeconds s"
    else -> "Paused"
}

private fun AcquisitionReason.text(): String = when (this) {
    AcquisitionReason.STARTED -> "Finding out if you're moving"
    AcquisitionReason.STATE_LOST -> "No recent GPS fix, checking again"
    AcquisitionReason.POSSIBLE_START -> "You may have started moving"
    AcquisitionReason.POSSIBLE_STOP -> "You may have stopped"
    AcquisitionReason.PROBE_MISSED -> "The last check found no position"
    AcquisitionReason.UNSETTLED -> "Can't tell yet if you're moving"
    AcquisitionReason.SEND_PENDING -> "Waiting until an update is confirmed"
    AcquisitionReason.MOVING -> "You're moving"
    AcquisitionReason.STATIONARY -> "You're standing still"
    AcquisitionReason.PROBE_DUE -> "Checking if you're still here"
    AcquisitionReason.LOW_BATTERY -> "Battery is below 15%"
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

private fun MovementStatus.valueText(): String = when (this) {
    MovementStatus.NotSharing -> "—"
    MovementStatus.PreciseLocationNeeded -> "Unknown"
    is MovementStatus.Reading -> when (state) {
        MovementState.MOVING -> "Moving"
        MovementState.STATIONARY -> "Stationary"
        MovementState.UNKNOWN -> "Unknown"
    }
}

private fun MovementStatus.reasonText(): String? = when (this) {
    MovementStatus.NotSharing -> null
    MovementStatus.PreciseLocationNeeded -> "Needs precise location"
    is MovementStatus.Reading -> when (reason) {
        MovementReason.NOT_ENOUGH_EVIDENCE -> "Not enough data yet"
        MovementReason.SPEED_ABOVE_ENTER -> "GPS speed shows movement"
        MovementReason.SPEED_BELOW_EXIT -> "GPS speed shows you're still"
        MovementReason.GAP -> "No recent GPS fix"
        MovementReason.OUTLIERS -> "GPS positions jumped"
    }
}

private fun SendStats.comparisonText(): String = when {
    baseline > sends -> "${((baseline - sends) * 100f / baseline).roundToInt()}% fewer updates than a fixed 30 s interval"
    sends > baseline -> "${sends - baseline} more than a fixed 30 s interval, because you were moving"
    else -> "Same as a fixed 30 s interval so far"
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
