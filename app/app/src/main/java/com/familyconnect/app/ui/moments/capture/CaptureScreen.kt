package com.familyconnect.app.ui.moments.capture

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.chat.thread.ChatPhotoEncoder
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Create Moment (F12, F13): 1–10 photos from the Photo Picker, a caption and an optional typed place.
 * The same screen edits the author's own moment (W3-N9): caption and place only, photos stay.
 */
@Composable
internal fun CaptureScreen(vm: CaptureViewModel, onBack: () -> Unit, onPosted: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = LocalAppToastState.current
    LaunchedEffect(state.status) {
        if (state.status == PostStatus.Queued) toast.show("Saved. It will be posted when you are back online.")
        if (state.status == PostStatus.Posted || state.status == PostStatus.Queued) onPosted()
    }
    // Android Photo Picker: no storage permission. Each photo is downscaled and re-encoded (drops EXIF/GPS).
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(CaptureUiState.MAX_PHOTOS)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val jpegs = withContext(Dispatchers.IO) {
                uris.map { runCatching { ChatPhotoEncoder.encode(context.contentResolver, it) }.getOrDefault(ByteArray(0)) }
            }
            vm.addPhotos(jpegs)
        }
    }
    val posting = state.status == PostStatus.Posting
    val editing = state.editing != null
    AppScreenLayout(if (editing) "Edit moment" else "Share a moment", onBack) {
        when (val status = state.status) {
            PostStatus.Loading -> {
                item { CircularProgressIndicator() }
                return@AppScreenLayout
            }
            is PostStatus.Unavailable -> {
                item {
                    Text(status.message)
                    if (status.canRetry) AppButton("Try again", vm::retryLoad, modifier = Modifier.padding(top = AppSpacing.small))
                }
                return@AppScreenLayout
            }
            else -> Unit
        }
        if (editing) {
            item { Text("Photos can't be changed after posting.", style = MaterialTheme.typography.bodySmall) }
        } else item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                items(state.photos, key = { it.key }) { photo -> DraftThumbnail(photo, enabled = !posting) { vm.removePhoto(photo.key) } }
            }
            AppButton(
                text = if (state.photos.isEmpty()) "Choose photos" else "Add photos (${state.photos.size}/${CaptureUiState.MAX_PHOTOS})",
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                style = AppButtonStyle.Outlined,
                enabled = !posting && state.photos.size < CaptureUiState.MAX_PHOTOS,
                leadingIcon = { Icon(Lucide.Image, null) },
                modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.small),
            )
            state.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item {
            val tooLong = state.caption.trim().length > CaptureUiState.MAX_CAPTION
            AppTextField(
                state.caption, vm::updateCaption, "Write a caption", Modifier.fillMaxWidth(),
                error = if (tooLong) "At most ${CaptureUiState.MAX_CAPTION} characters" else null,
                enabled = !posting, singleLine = false, minLines = 2, maxLines = 6,
            )
        }
        item {
            Text("Place (optional)", style = MaterialTheme.typography.titleMedium)
            Text("Type where it happened. Your current location is never added.", style = MaterialTheme.typography.bodySmall)
            val tooLong = state.placeLabel.trim().length > CaptureUiState.MAX_PLACE
            AppTextField(
                state.placeLabel, vm::updatePlace, "e.g. Da Lat", Modifier.fillMaxWidth(),
                error = if (tooLong) "At most ${CaptureUiState.MAX_PLACE} characters" else null, enabled = !posting,
            )
        }
        item {
            (state.status as? PostStatus.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
            AppButton(
                text = when {
                    state.status is PostStatus.Failed -> "Retry"
                    editing -> "Save"
                    else -> "Post"
                },
                onClick = vm::post,
                enabled = state.canPost,
                isLoading = posting,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun DraftThumbnail(photo: DraftPhoto, enabled: Boolean, onRemove: () -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, photo.key) {
        value = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg.size)?.asImageBitmap() }
    }
    Box(Modifier.size(96.dp).clip(AppShapes.small)) {
        bitmap?.let { Image(it, "Picked photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        AppIconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Lucide.X, "Remove photo") }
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
