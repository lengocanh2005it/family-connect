package com.familyconnect.app.ui.moments.capture

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.IOException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.moments.capture.components.CapturePreview

@Composable
internal fun CaptureScreen(vm: CaptureViewModel, onBack: () -> Unit) {
    val caption by vm.caption.collectAsStateWithLifecycle()
    val attachPlace by vm.attachPlace.collectAsStateWithLifecycle()
    val audienceId by vm.audienceId.collectAsStateWithLifecycle()
    val cameraError by vm.cameraError.collectAsStateWithLifecycle()
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    val context = LocalContext.current
    BackHandler(onBack = { selectedImage = null; vm.discardPhoto(); onBack() })
    LaunchedEffect(selectedImage) {
        val uri = selectedImage ?: return@LaunchedEffect
        try {
            val bitmap = withContext(Dispatchers.IO) {
                decodeSelectedPhoto(context.contentResolver, uri)
            }
            vm.setCameraError(null)
            vm.capture(bitmap)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            vm.setCameraError("Unable to read the photo. Please choose another one.")
        }
        selectedImage = null
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { photo ->
        if (photo != null) selectedImage = null
        vm.capture(photo)
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            selectedImage = uri
            vm.setCameraError(null)
        }
    }
    AppScreenLayout("Share a moment", onBack) {
        item {
            CapturePreview(vm.capturedPhoto)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                AppButton(text = if (vm.capturedPhoto == null) "Open camera" else "Retake", style = AppButtonStyle.Outlined, onClick = {
                vm.setCameraError(null)
                try { camera.launch(null) }
                catch (_: ActivityNotFoundException) { vm.setCameraError("No camera app is available on this device.") }
                catch (_: SecurityException) { vm.setCameraError("Unable to open the camera. Check your device permissions.") }
                }, modifier = Modifier.weight(1f))
                AppButton(text = "Choose photo", style = AppButtonStyle.Outlined, onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, modifier = Modifier.weight(1f))
            }
            cameraError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item { AppTextField(caption, vm::updateCaption, "Lorem ipsum dolor sit amet…", Modifier.fillMaxWidth(), singleLine = false, minLines = 2, maxLines = 6) }
        item {
            Text("Share with", style = MaterialTheme.typography.titleMedium)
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
                    Text("Attach sample location")
                    Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = attachPlace, onCheckedChange = vm::setAttachPlace)
            }
        }
        item {
            Text("Moment sharing is not available yet.", style = MaterialTheme.typography.bodySmall)
            AppButton(
                text = "Share moment",
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
}

internal fun decodeSelectedPhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    val orientation = try {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1200) sampleSize *= 2
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    } ?: throw IOException("Cannot decode image")
    val transform = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
        }
    }
    if (transform.isIdentity) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}
