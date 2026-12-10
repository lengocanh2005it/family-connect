package com.familyconnect.app.ui.context

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.location.UpdateDecision
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ContextScreen(vm: ContextViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toast = rememberAppToastState()
    val error = state as? ContextUiState.Error
    val content = state as? ContextUiState.Content ?: error?.previous ?: (state as? ContextUiState.Loading)?.previous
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
        if (error != null) toast.show("Không đọc được trạng thái.", AppToastType.Error,
            duration = AppToastDuration.Indefinite, action = AppToastAction("Thử lại", vm::refresh))
    }
    AppToastContainer(state = toast) {
        AppScreenLayout("Context", onBack) {
            if (state == ContextUiState.Empty) item { Text("Chưa có dữ liệu trạng thái.") }
            content?.let { data ->
                val info = data.snapshot
                item { Text("Chia sẻ vị trí", style = MaterialTheme.typography.titleMedium) }
                item { Text("${data.shareStatus}" + (info.share?.let { " · ${it.shortId} · Còn ${data.remainingSeconds}s" } ?: "")) }
                item { Text("Gửi thành công lần cuối: ${info.share?.lastSentAt ?: "Chưa có"}") }
                item { Text("GPS trên thiết bị: ${info.updateContext.accuracyM?.let { "$it m" } ?: "—"} · ${info.updateContext.speedMps?.let { "$it m/s" } ?: "—"} · ${data.fixAgeSeconds?.let { "${it}s trước" } ?: "Chưa có mẫu"}") }
                if (data.accuracyLow) item { Text("Độ chính xác GPS thấp (ACCURACY_LOW)") }
                item { Text("Freshness từ server: ${reading?.freshness ?: "Chưa có"}") }
                item { Text("Latency mẫu thử · GPS → Server → Hiển thị (đồng hồ thiết bị và server)") }
                if (latency.isEmpty()) item { Text("Chưa có mẫu đo.") }
                latency.forEach { sample ->
                    item { Text("${sample.receivedAt} · ${sample.captureToReceiveMs} ms → ${sample.receiveToRenderMs} ms") }
                }
                item { Text("Pin: ${info.updateContext.batteryPct?.let { "$it%" } ?: "—"}") }
                item { Text("Đang áp dụng: ${info.share?.applied?.label() ?: "—"}") }
                data.recommended?.let { item { Text("Theo bối cảnh thiết bị: ${it.label()}") } }
                item { Text(if (info.online) "Online" else "Offline", style = MaterialTheme.typography.titleMedium) }
                item { Text("Chờ đồng bộ: ${data.pendingCount}\n" + OutboxState.entries.joinToString(" · ") { "$it ${data.count(it)}" }) }
                item { Text("Kết quả đồng bộ gần nhất: " + (info.lastSyncAt?.let {
                    "${if (info.lastSyncFailed) "Gửi lỗi" else "Đã gửi"} · $it"
                } ?: "Chưa có")) }
                item { Text("Vị trí khi dùng app: ${when (info.foreground) {
                    LocationPermission.PRECISE -> "Chính xác"
                    LocationPermission.APPROXIMATE -> "Gần đúng"
                    LocationPermission.DENIED -> "Chưa cấp"
                }}\nVị trí nền: ${permissionLabel(info.background)}\nThông báo: ${permissionLabel(info.notifications)}") }
                if (data.missingPermissions) item {
                    AppButton("Mở cài đặt ứng dụng", onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    })
                }
                item { AppButton("Sao chép log", onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                        ClipData.newPlainText("Context log", data.logJson(latency)),
                    )
                }) }
            }
            item { AppButton("Làm mới trạng thái", onClick = vm::refresh) }
        }
        AppLoadingOverlay(state is ContextUiState.Loading)
    }
}

private fun permissionLabel(granted: Boolean) = if (granted) "Đã cấp" else "Chưa cấp"

private fun UpdateDecision.label(): String = "${interval.seconds}s · " + when (reason) {
    "MOVING" -> "Đang di chuyển"
    "LOW_BATTERY" -> "Pin yếu (< 15%)"
    "STATIONARY" -> "Đứng yên"
    "POOR_ACCURACY_FALLBACK" -> "Độ chính xác GPS thấp"
    else -> "Mặc định"
}

private data class SampleLatency(val capturedAt: Instant, val receivedAt: Instant, val renderedAt: Instant) {
    val captureToReceiveMs get() = Duration.between(capturedAt, receivedAt).toMillis()
    val receiveToRenderMs get() = Duration.between(receivedAt, renderedAt).toMillis()
}

private fun ContextUiState.Content.logJson(latency: List<SampleLatency>) = JSONObject(mapOf(
    "shareStatus" to shareStatus, "shareId" to snapshot.share?.shortId, "remainingSeconds" to remainingSeconds,
    "lastSentAt" to snapshot.share?.lastSentAt?.toString(), "accuracyM" to snapshot.updateContext.accuracyM,
    "accuracyLow" to accuracyLow, "speedMps" to snapshot.updateContext.speedMps, "fixAgeSeconds" to fixAgeSeconds,
    "batteryPct" to snapshot.updateContext.batteryPct, "appliedSeconds" to snapshot.share?.applied?.interval?.seconds,
    "appliedReason" to snapshot.share?.applied?.reason, "recommendedSeconds" to recommended?.interval?.seconds,
    "recommendedReason" to recommended?.reason, "online" to snapshot.online, "pendingCount" to pendingCount,
    "outbox" to JSONObject(OutboxState.entries.associate { it.name to count(it) }),
    "lastSyncAt" to snapshot.lastSyncAt?.toString(),
    "lastSyncFailed" to snapshot.lastSyncFailed, "foreground" to snapshot.foreground.name,
    "background" to snapshot.background, "notifications" to snapshot.notifications,
    "serverFreshness" to (snapshot.reading?.freshness ?: JSONObject.NULL),
    "sampleLatency" to JSONArray(latency.map { JSONObject(mapOf(
        "receivedAt" to it.receivedAt.toString(), "captureToReceiveMs" to it.captureToReceiveMs,
        "receiveToRenderMs" to it.receiveToRenderMs,
    )) }),
)).toString()
