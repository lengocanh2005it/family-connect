package com.familyconnect.app.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.familyconnect.app.api.moments.MediaService
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface MediaImageLoader {
    fun clear()

    fun cached(mediaId: String): Bitmap?

    suspend fun load(mediaId: String, maxEdgePx: Int = PHOTO_MAX_EDGE_PX): Bitmap
}

@Singleton
internal class AuthenticatedMediaImageLoader @Inject constructor(
    private val service: MediaService,
) : MediaImageLoader {
    private val cache = object : LruCache<String, Bitmap>(cacheSizeKb()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    private var generation = 0L

    override fun clear() = synchronized(cache) {
        generation++
        cache.evictAll()
    }

    override fun cached(mediaId: String): Bitmap? = cache.get(mediaId)

    override suspend fun load(mediaId: String, maxEdgePx: Int): Bitmap {
        val started = synchronized(cache) {
            cache.get(mediaId)?.let { return it }
            generation
        }
        val response = service.download(mediaId)
        val body = response.body()
        if (!response.isSuccessful || body == null) throw IOException("Media $mediaId failed: HTTP ${response.code()}")
        val bitmap = withContext(Dispatchers.IO) { body.use { decodeSampled(it.bytes(), maxEdgePx) } }
        synchronized(cache) {
            if (started != generation) {
                bitmap.recycle()
                throw kotlinx.coroutines.CancellationException("Media session ended")
            }
            cache.put(mediaId, bitmap)
        }
        return bitmap
    }

    private fun decodeSampled(bytes: ByteArray, maxEdgePx: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not an image")
        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= maxEdgePx) sampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?: throw IOException("Cannot decode image")
    }

    private companion object {
        fun cacheSizeKb() = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
    }
}
