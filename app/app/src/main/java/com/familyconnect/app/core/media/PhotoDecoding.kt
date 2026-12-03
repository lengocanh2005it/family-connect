package com.familyconnect.app.core.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.IOException

internal const val PHOTO_MAX_EDGE_PX = 1600

internal fun decodeOrientedPhoto(
    resolver: ContentResolver,
    uri: Uri,
    maxEdge: Int = PHOTO_MAX_EDGE_PX,
    rotation: Int = 0,
    crop: PhotoCrop? = null,
): Bitmap {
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
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxEdge) sampleSize *= 2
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
        if (rotation % 360 != 0) postRotate(rotation.toFloat())
    }
    val upright = if (transform.isIdentity) bitmap else {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }
    return crop?.let { upright.cropTo(it) } ?: upright
}

internal data class PhotoCrop(val left: Float, val top: Float, val width: Float, val height: Float) {
    fun clamped(): PhotoCrop {
        val w = width.coerceIn(MIN_FRACTION, 1f)
        val h = height.coerceIn(MIN_FRACTION, 1f)
        return PhotoCrop(left.coerceIn(0f, 1f - w), top.coerceIn(0f, 1f - h), w, h)
    }

    val isWhole: Boolean get() = left <= 0f && top <= 0f && width >= 1f && height >= 1f

    private companion object {
        const val MIN_FRACTION = .05f
    }
}

private fun Bitmap.cropTo(crop: PhotoCrop): Bitmap {
    val c = crop.clamped()
    if (c.isWhole) return this
    val x = (c.left * width).toInt().coerceIn(0, width - 1)
    val y = (c.top * height).toInt().coerceIn(0, height - 1)
    val w = (c.width * width).toInt().coerceIn(1, width - x)
    val h = (c.height * height).toInt().coerceIn(1, height - y)
    return Bitmap.createBitmap(this, x, y, w, h).also { if (it !== this) recycle() }
}
