package com.familyconnect.app.ui.moments.capture.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.R
import com.familyconnect.app.core.media.decodeOrientedPhoto
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.CapturedPhoto
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PhotoCropDialog(photo: CapturedPhoto, onDone: (PhotoCrop) -> Unit, onDismiss: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val bitmap by produceState<Bitmap?>(null, photo.uri, photo.rotation) {
        value = try {
            withContext(Dispatchers.IO) { decodeOrientedPhoto(resolver, Uri.parse(photo.uri), rotation = photo.rotation) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
    val framing = remember(photo.uri, photo.rotation) { CropFraming() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = AppSpacing.small, vertical = AppSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconButton(onClick = onDismiss) { Icon(Lucide.X, contentDescription = stringResource(R.string.moments_cancel_crop), tint = Color.White) }
                Text(
                    stringResource(R.string.moments_crop_photo),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                AppButton(
                    text = stringResource(R.string.moments_done),
                    onClick = { framing.crop()?.let(onDone) ?: onDismiss() },
                    style = AppButtonStyle.Secondary,
                    size = AppButtonSize.Small,
                    enabled = bitmap != null,
                )
            }
            // The photo never paints outside this area, so the bars above and below stay clear.
            Box(
                Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(AppSpacing.regular),
                contentAlignment = Alignment.Center,
            ) {
                val image = bitmap
                if (image == null) {
                    CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    val imageBitmap = remember(image) { image.asImageBitmap() }
                    CropCanvas(imageBitmap, framing) { size ->
                        framing.setUp(size, IntSize(image.width, image.height), photo.crop)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.moments_crop_help),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = .7f),
                )
                TextButton(onClick = framing::reset) { Text(stringResource(R.string.moments_reset), color = Color.White) }
            }
        }
    }
}

@Composable
private fun CropCanvas(image: ImageBitmap, framing: CropFraming, onSize: (Size) -> Unit) {
    val cropDescription = stringResource(R.string.moments_crop_area_description)
    Canvas(
        // The frame is laid out from the canvas's real size, measured here.
        Modifier.fillMaxSize()
            .clipToBounds()
            .onSizeChanged { onSize(it.toSize()) }
            .semantics { contentDescription = cropDescription }
            .pointerInput(framing) {
                detectTransformGestures { centroid, pan, zoom, _ -> framing.transform(centroid, pan, zoom) }
            },
    ) {
        val frame = framing.frame
        if (frame == Rect.Zero) return@Canvas
        val shown = framing.imageRect
        drawImage(
            image,
            dstOffset = IntOffset(shown.left.roundToInt(), shown.top.roundToInt()),
            dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()),
        )
        clipRect(frame.left, frame.top, frame.right, frame.bottom, clipOp = ClipOp.Difference) {
            drawRect(Color.Black.copy(alpha = .6f))
        }
        val thin = Color.White.copy(alpha = .35f)
        for (i in 1..2) {
            val x = frame.left + frame.width * i / 3
            val y = frame.top + frame.height * i / 3
            drawLine(thin, Offset(x, frame.top), Offset(x, frame.bottom), strokeWidth = 1.dp.toPx())
            drawLine(thin, Offset(frame.left, y), Offset(frame.right, y), strokeWidth = 1.dp.toPx())
        }
        drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(2.dp.toPx()))
    }
}

private class CropFraming {
    private var imageSize = IntSize.Zero
    private var zoom by mutableFloatStateOf(1f)
    private var offset by mutableStateOf(Offset.Zero)

    var frame by mutableStateOf(Rect.Zero)
        private set

    private val baseScale: Float
        get() = if (imageSize.width == 0) 1f else max(frame.width / imageSize.width, frame.height / imageSize.height)

    private val shownSize: Size get() = Size(imageSize.width * baseScale * zoom, imageSize.height * baseScale * zoom)

    val imageRect: Rect
        get() = Rect(Offset(frame.center.x + offset.x - shownSize.width / 2, frame.center.y + offset.y - shownSize.height / 2), shownSize)

    fun setUp(area: Size, imageSize: IntSize, crop: PhotoCrop?) {
        this.imageSize = imageSize
        val frameWidth = minOf(area.width, area.height * FRAME_ASPECT)
        val frameHeight = frameWidth / FRAME_ASPECT
        frame = Rect(Offset((area.width - frameWidth) / 2, (area.height - frameHeight) / 2), Size(frameWidth, frameHeight))
        if (crop == null) return reset()
        val c = crop.clamped()
        zoom = (frame.width / c.width / (imageSize.width * baseScale)).coerceIn(1f, MAX_ZOOM)
        offset = clamp(
            Offset(
                shownSize.width / 2 - frame.width / 2 - c.left * shownSize.width,
                shownSize.height / 2 - frame.height / 2 - c.top * shownSize.height,
            ),
        )
    }

    fun reset() {
        zoom = 1f
        offset = Offset.Zero
    }

    fun transform(centroid: Offset, pan: Offset, zoomChange: Float) {
        val next = (zoom * zoomChange).coerceIn(1f, MAX_ZOOM)
        val factor = next / zoom
        val anchor = centroid - frame.center
        zoom = next
        offset = clamp((offset - anchor) * factor + anchor + pan)
    }

    fun crop(): PhotoCrop? {
        if (imageSize.width == 0 || frame.width == 0f) return null
        val shown = shownSize
        return PhotoCrop(
            left = (shown.width / 2 - offset.x - frame.width / 2) / shown.width,
            top = (shown.height / 2 - offset.y - frame.height / 2) / shown.height,
            width = frame.width / shown.width,
            height = frame.height / shown.height,
        ).clamped()
    }

    private fun clamp(value: Offset): Offset {
        val maxX = ((shownSize.width - frame.width) / 2).coerceAtLeast(0f)
        val maxY = ((shownSize.height - frame.height) / 2).coerceAtLeast(0f)
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    private companion object {
        const val FRAME_ASPECT = 4f / 5f
        const val MAX_ZOOM = 5f
    }
}
