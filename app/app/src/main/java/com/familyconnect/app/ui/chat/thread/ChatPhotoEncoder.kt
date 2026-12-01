package com.familyconnect.app.ui.chat.thread

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import com.familyconnect.app.ui.moments.capture.decodeSelectedPhoto
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Turns a picked photo into the JPEG the chat uploads: upright, longest side at most 1920 px,
 * quality 80 (the same budget as Create Moment, W2-H4). The server strips EXIF/GPS anyway (#32);
 * re-encoding here also drops it before the photo leaves the phone.
 */
internal object ChatPhotoEncoder {
    private const val MAX_SIDE = 1920
    private const val QUALITY = 80

    /** Runs off the main thread. Throws if the photo cannot be read or decoded. */
    fun encode(resolver: ContentResolver, uri: Uri): ByteArray {
        // Reuses the Photo Picker PoC decoder (PR #80): sampled down and EXIF-rotated.
        val decoded = decodeSelectedPhoto(resolver, uri)
        val scale = MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
        val bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true)
                .also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }
}
