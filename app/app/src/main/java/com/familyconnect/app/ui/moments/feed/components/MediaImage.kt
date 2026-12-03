package com.familyconnect.app.ui.moments.feed.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ImageOff
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.core.media.MediaImageLoader
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface MediaImageEntryPoint {
    fun mediaImageLoader(): MediaImageLoader
}

private sealed interface MediaImageState {
    data object Loading : MediaImageState
    data class Ready(val bitmap: Bitmap) : MediaImageState
    data object Failed : MediaImageState
}

@Composable
internal fun MediaImage(mediaId: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    if (LocalInspectionMode.current) {
        Box(modifier.background(colors.surfaceContainerHigh))
        return
    }
    if (mediaId == null) {
        Box(modifier.background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Lucide.ImageOff, contentDescription = "Photo unavailable", tint = colors.onSurfaceVariant)
        }
        return
    }
    val context = LocalContext.current.applicationContext
    val loader = remember(context) {
        EntryPointAccessors.fromApplication(context, MediaImageEntryPoint::class.java).mediaImageLoader()
    }
    val state by produceState(loader.cached(mediaId)?.let(MediaImageState::Ready) ?: MediaImageState.Loading, mediaId) {
        if (value is MediaImageState.Ready) return@produceState
        value = try {
            MediaImageState.Ready(loader.load(mediaId))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            MediaImageState.Failed
        }
    }
    Box(modifier.background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        when (val current = state) {
            MediaImageState.Loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            MediaImageState.Failed -> Icon(Lucide.ImageOff, contentDescription = "Photo unavailable", tint = colors.onSurfaceVariant)
            is MediaImageState.Ready -> Image(
                remember(current.bitmap) { current.bitmap.asImageBitmap() },
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
