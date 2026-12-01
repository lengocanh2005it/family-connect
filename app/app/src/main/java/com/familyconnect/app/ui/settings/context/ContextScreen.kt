package com.familyconnect.app.ui.settings.context

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.device.LocationPermissionLevel
import com.familyconnect.app.core.location.ShareSendMode
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Duration

@Composable
internal fun ContextScreen(vm: ContextViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val toast = LocalAppToastState.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    AppScreenLayout("Context", onBack) {
        when (val current = state) {
            ContextUiState.Loading -> item { CircularProgressIndicator() }
            is ContextUiState.Content -> {
                val s = current.snapshot
                item {
                    Section("This phone") {
                        Line("Network", networkText(s.connectivity.online, s.connectivity.airplaneMode))
                        Line("Location permission", permissionText(s.permission))
                        Line("Location setting", if (s.locationServicesOn) "On" else "Off")
                        Line("Last fix accuracy", s.lastFixAccuracyMeters?.let { "±${it.toInt()} m" } ?: "No fix yet")
                        Line("Last fix age", s.lastFixAge?.let(::durationText) ?: "No fix yet")
                        Line("Battery", s.batteryPct?.let { "$it%" } ?: "Unknown")
                    }
                }
                item {
                    Section("My share (from the server)") {
                        when (val share = s.ownShare) {
                            OwnShareState.Loading -> Line("State", "Loading…")
                            is OwnShareState.Unavailable -> Line("State", share.message)
                            is OwnShareState.Known -> {
                                Line("State", shareText(share.freshness))
                                Line("Server freshness", share.freshness.name)
                                Line("Low accuracy", if (share.accuracyLow) "Yes" else "No")
                            }
                        }
                        Line("Outbox", "Not on this build yet")
                    }
                }
                item {
                    Section("Update interval") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Adaptive updates")
                                Text(
                                    "15 s when moving, 90 s when still. Off: every 30 s.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = s.sendMode == ShareSendMode.ADAPTIVE, onCheckedChange = vm::setAdaptive)
                        }
                        Line("Every", durationText(s.update.interval))
                        Text(s.update.reason, style = MaterialTheme.typography.bodySmall)
                        s.sendLog?.let { log ->
                            Line("Sends this share", "${log.acknowledged} of ${log.attempts}")
                            Line("Fixed 30 s would send", "${log.baselineSends}")
                        }
                    }
                }
                item {
                    Section("Latency of the last samples") {
                        Text(
                            "Capture → server → this phone, measured on the test devices. Not production monitoring.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (s.latency.isEmpty()) Text("No samples yet.")
                        s.latency.forEach { row ->
                            Line(row.label, "${durationText(row.captureToReceive)} → ${durationText(row.receiveToRender)}")
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                        AppButton("Copy log", onClick = {
                            clipboard.setText(AnnotatedString(s.toLogJson()))
                            toast.show("Context log copied (no coordinates).")
                        })
                        AppButton("Refresh", onClick = vm::refreshServer, style = AppButtonStyle.Secondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(shape = AppShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun networkText(online: Boolean, airplane: Boolean): String = when {
    online && airplane -> "Online (airplane mode, Wi-Fi)"
    online -> "Online"
    airplane -> "Offline (airplane mode)"
    else -> "Offline"
}

private fun permissionText(level: LocationPermissionLevel): String = when (level) {
    LocationPermissionLevel.PRECISE -> "Precise"
    LocationPermissionLevel.APPROXIMATE -> "Approximate"
    LocationPermissionLevel.DENIED -> "Denied"
}

private fun shareText(freshness: Freshness): String = when (freshness) {
    Freshness.FRESH, Freshness.STALE, Freshness.UNKNOWN -> "Sharing"
    Freshness.SHARING_OFF -> "Stopped"
    Freshness.NOT_SHARING -> "Not sharing"
}

private fun durationText(duration: Duration): String {
    val seconds = duration.seconds
    return when {
        duration.isNegative -> "${duration.toMillis()} ms (clock skew)"
        seconds < 1 -> "${duration.toMillis()} ms"
        seconds < 120 -> "$seconds s"
        else -> "${seconds / 60} min"
    }
}
