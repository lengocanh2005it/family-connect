package com.familyconnect.app.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface UploadPhotoEncoder {
    suspend fun encode(uri: String, rotation: Int = 0, crop: PhotoCrop? = null): ByteArray
}

internal class JpegUploadPhotoEncoder @Inject constructor(
    @ApplicationContext private val context: Context,
) : UploadPhotoEncoder {
    override suspend fun encode(uri: String, rotation: Int, crop: PhotoCrop?): ByteArray = withContext(Dispatchers.IO) {
        val bitmap = decodeOrientedPhoto(context.contentResolver, Uri.parse(uri), rotation = rotation, crop = crop)
        try {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val JPEG_QUALITY = 85
    }
}
