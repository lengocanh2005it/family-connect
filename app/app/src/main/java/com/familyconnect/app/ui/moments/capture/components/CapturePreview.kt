package com.familyconnect.app.ui.moments.capture.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Crop
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.Trash2
import com.familyconnect.app.core.media.decodeOrientedPhoto
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.CapturedPhoto
import com.familyconnect.app.ui.moments.capture.MAX_PHOTOS
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface PreviewImage {
    data object Loading : PreviewImage
    data class Ready(val bitmap: Bitmap) : PreviewImage
    data object Broken : PreviewImage
}

internal data class PhotoEditActions(
    val onCrop: () -> Unit,
    val onRotate: () -> Unit,
    val onRetake: () -> Unit,
    val onDelete: () -> Unit,
)

@Composable
internal fun CapturePreview(photo: CapturedPhoto?, onTakePhoto: () -> Unit, edits: PhotoEditActions? = null) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(AppShapes.card).background(colors.surfaceContainerLow)
            .then(if (photo != null) Modifier.border(3.dp, colors.secondary, AppShapes.card) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (photo == null) {
            Column(
                Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.moments_take_photo), role = Role.Button, onClick = onTakePhoto),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small, Alignment.CenterVertically),
            ) {
                Icon(Lucide.Camera, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
                Text(stringResource(R.string.moments_tap_take_photo), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        } else {
            PhotoImage(photo)
            if (edits != null) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(AppSpacing.medium),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
                ) {
                    OverlayButton(Lucide.Crop, stringResource(R.string.moments_crop_photo), edits.onCrop)
                    OverlayButton(Lucide.RotateCw, stringResource(R.string.moments_rotate_photo), edits.onRotate)
                    OverlayButton(Lucide.RefreshCw, stringResource(R.string.moments_retake_photo), edits.onRetake)
                    OverlayButton(Lucide.Trash2, stringResource(R.string.moments_delete_photo), edits.onDelete)
                }
            }
        }
    }
}

@Composable
private fun OverlayButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f))
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, Modifier.size(18.dp), tint = Color.White)
    }
}

@Composable
internal fun CapturePhotoStrip(
    photos: List<CapturedPhoto>,
    selected: Int,
    canAdd: Boolean,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    LaunchedEffect(selected, photos.size) { if (selected in photos.indices) list.animateScrollToItem(selected) }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        itemsIndexed(photos, key = { _, photo -> photo.uri }) { index, photo ->
            val isSelected = index == selected
            val photoDescription = stringResource(R.string.moments_photo_number, index + 1, photos.size)
            Box(
                Modifier.size(THUMB_SIZE).clip(AppShapes.small).background(colors.surfaceContainer)
                    .then(if (isSelected) Modifier.border(2.dp, colors.secondary, AppShapes.small) else Modifier)
                    .clickable(onClickLabel = stringResource(R.string.moments_show_photo, index + 1), role = Role.Button) { onSelect(index) }
                    .semantics {
                        contentDescription = photoDescription
                        this.selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                PhotoImage(photo, maxEdge = THUMB_EDGE_PX, showTakenAt = false)
            }
        }
        if (canAdd) item(key = "add") {
            val addPhotoLabel = stringResource(R.string.moments_add_photo)
            val photoCountLabel = pluralStringResource(R.plurals.moments_photos_count, photos.size, photos.size)
            Column(
                Modifier.size(THUMB_SIZE).clip(AppShapes.small).background(colors.surfaceContainer)
                    .clickable(onClickLabel = addPhotoLabel, role = Role.Button, onClick = onAdd)
                    .semantics { contentDescription = "$addPhotoLabel, $photoCountLabel" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Icon(Lucide.Plus, contentDescription = addPhotoLabel, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Text("${photos.size}/$MAX_PHOTOS", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun rememberPhotoBitmap(photo: CapturedPhoto, maxEdge: Int?): State<PreviewImage> {
    val resolver = LocalContext.current.contentResolver
    return produceState<PreviewImage>(PreviewImage.Loading, photo.uri, photo.rotation, photo.crop, maxEdge) {
        value = PreviewImage.Loading
        value = try {
            PreviewImage.Ready(
                withContext(Dispatchers.IO) {
                    val uri = Uri.parse(photo.uri)
                    if (maxEdge == null) decodeOrientedPhoto(resolver, uri, rotation = photo.rotation, crop = photo.crop)
                    else decodeOrientedPhoto(resolver, uri, maxEdge = maxEdge, rotation = photo.rotation, crop = photo.crop)
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            PreviewImage.Broken
        }
    }
}

@Composable
private fun PhotoImage(photo: CapturedPhoto, maxEdge: Int? = null, showTakenAt: Boolean = true) {
    val image by rememberPhotoBitmap(photo, maxEdge)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    when (val current = image) {
        PreviewImage.Loading -> CircularProgressIndicator(Modifier.size(if (showTakenAt) 40.dp else 20.dp), strokeWidth = 2.dp)
        PreviewImage.Broken -> Text(
            if (showTakenAt) stringResource(R.string.moments_unable_show_photo) else "!",
            color = MaterialTheme.colorScheme.error,
        )
        is PreviewImage.Ready -> Box(Modifier.fillMaxSize()) {
            Image(
                current.bitmap.asImageBitmap(),
                contentDescription = if (showTakenAt) stringResource(R.string.moments_captured_photo) else null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (showTakenAt) {
                Text(
                    formatTakenAt(photo.takenAtMillis, locale),
                    Modifier.align(Alignment.BottomStart).padding(AppSpacing.medium)
                        .background(Color.Black.copy(alpha = .4f), AppShapes.pill)
                        .padding(horizontal = AppSpacing.small + AppSpacing.tiny, vertical = AppSpacing.tiny),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
            }
        }
    }
}

private val THUMB_SIZE = 64.dp
private const val THUMB_EDGE_PX = 256

private fun formatTakenAt(millis: Long, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
