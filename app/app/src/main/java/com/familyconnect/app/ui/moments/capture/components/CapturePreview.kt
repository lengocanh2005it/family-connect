package com.familyconnect.app.ui.moments.capture.components

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.CapturedPhoto
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface PreviewImage {
    data object Loading : PreviewImage
    data class Ready(val bitmap: Bitmap) : PreviewImage
    data object Broken : PreviewImage
}

@Composable
internal fun CapturePreview(photo: CapturedPhoto?, onTakePhoto: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(AppShapes.card).background(colors.surfaceContainerLow)
            .then(if (photo != null) Modifier.border(3.dp, colors.secondary, AppShapes.card) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (photo == null) {
            Column(
                Modifier.fillMaxSize().clickable(onClickLabel = "Take photo", role = Role.Button, onClick = onTakePhoto),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small, Alignment.CenterVertically),
            ) {
                Icon(Lucide.Camera, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
                Text("Tap to take a photo", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        } else {
            PhotoImage(photo)
        }
    }
}

@Composable
private fun PhotoImage(photo: CapturedPhoto) {
    val resolver = LocalContext.current.contentResolver
    val image by produceState<PreviewImage>(PreviewImage.Loading, photo.uri) {
        value = try {
            PreviewImage.Ready(withContext(Dispatchers.IO) { decodePhoto(resolver, Uri.parse(photo.uri)) })
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            PreviewImage.Broken
        }
    }
    when (val current = image) {
        PreviewImage.Loading -> CircularProgressIndicator()
        PreviewImage.Broken -> Text("Unable to show this photo", color = MaterialTheme.colorScheme.error)
        is PreviewImage.Ready -> Box(Modifier.fillMaxSize()) {
            Image(
                current.bitmap.asImageBitmap(),
                contentDescription = "Captured photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Text(
                formatTakenAt(photo.takenAtMillis),
                Modifier.align(Alignment.BottomStart).padding(AppSpacing.medium)
                    .background(Color.Black.copy(alpha = .4f), AppShapes.pill)
                    .padding(horizontal = AppSpacing.small + AppSpacing.tiny, vertical = AppSpacing.tiny),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
        }
    }
}

private val takenAtFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun formatTakenAt(millis: Long): String =
    takenAtFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private fun decodePhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Empty photo")
    val orientation = try {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1600) sampleSize *= 2
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    } ?: throw IOException("Cannot decode photo")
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
