package com.familyconnect.app.moments.capture

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.components.AppChoiceChip
import com.familyconnect.app.common.components.AppTextField
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.model.AppButtonStyle
import com.familyconnect.app.moments.capture.components.CapturePreview

@Composable
internal fun CaptureScreen(vm: CaptureViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val caption by vm.caption.collectAsStateWithLifecycle()
    val attachPlace by vm.attachPlace.collectAsStateWithLifecycle()
    val audienceId by vm.audienceId.collectAsStateWithLifecycle()
    val cameraError by vm.cameraError.collectAsStateWithLifecycle()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { photo ->
        vm.capture(photo)
    }
    AppScreenLayout("Gửi khoảnh khắc", onBack) {
        item {
            CapturePreview(vm.capturedPhoto)
        }
        item {
            AppButton(text = if (vm.capturedPhoto == null) "Mở camera" else "Chụp lại", style = AppButtonStyle.Outlined, onClick = {
                vm.setCameraError(null)
                try { camera.launch(null) }
                catch (_: ActivityNotFoundException) { vm.setCameraError("Thiết bị chưa có ứng dụng camera.") }
                catch (_: SecurityException) { vm.setCameraError("Không thể mở camera. Hãy kiểm tra quyền trên thiết bị.") }
            }, modifier = Modifier.fillMaxWidth())
            cameraError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item { AppTextField(caption, vm::updateCaption, "Lorem ipsum dolor sit amet…", Modifier.fillMaxWidth(), singleLine = false, minLines = 2, maxLines = 6) }
        item {
            Text("Chia sẻ với", style = MaterialTheme.typography.titleMedium)
            Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                items(vm.conversations, key = { it.id }) { recipient ->
                    AppChoiceChip(
                        text = recipient.name,
                        selected = audienceId == recipient.id,
                        onClick = { vm.selectAudience(recipient.id) },
                    )
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.MapPin, null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Đính kèm vị trí mẫu")
                    Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = attachPlace, onCheckedChange = vm::setAttachPlace)
            }
        }
        item {
            Text("Chia sẻ khoảnh khắc hiện chưa khả dụng.", style = MaterialTheme.typography.bodySmall)
            AppButton(
                text = "Chia sẻ khoảnh khắc",
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
}
