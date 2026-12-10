package com.familyconnect.app.core.media

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

internal interface CapturePhotoStore {
    fun newPhoto(): String

    fun delete(uri: String)

    fun exists(uri: String): Boolean
}

@Singleton
internal class CacheCapturePhotoStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : CapturePhotoStore {
    override fun newPhoto(): String {
        val dir = File(context.cacheDir, CAPTURE_DIR).apply { mkdirs() }
        val file = File.createTempFile("moment_", ".jpg", dir)
        return FileProvider.getUriForFile(context, "${context.packageName}.captures", file).toString()
    }

    override fun delete(uri: String) {
        runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
    }

    override fun exists(uri: String): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false
    }.getOrDefault(false)

    private companion object {
        const val CAPTURE_DIR = "captures"
    }
}
