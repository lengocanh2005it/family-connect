package com.familyconnect.app.ui.moments.feed.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.composables.icons.lucide.ImageOff
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrl

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface MediaImageEntryPoint {
    fun imageLoader(): ImageLoader
}

@Composable
internal fun MediaImage(mediaId: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (LocalInspectionMode.current) return@Box
        if (mediaId == null) {
            PhotoUnavailable()
            return@Box
        }

        val context = LocalContext.current.applicationContext
        val loader = remember(context) {
            EntryPointAccessors.fromApplication(context, MediaImageEntryPoint::class.java).imageLoader()
        }
        val request = remember(context, mediaId) {
            val url = BuildConfig.API_BASE_URL.toHttpUrl().newBuilder()
                .addPathSegments("v1/media")
                .addPathSegment(mediaId)
                .build()
            ImageRequest.Builder(context)
                .data(url.toString())
                // Private media must go through the server's access check on each request.
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        }
        var state by remember(request) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
        AsyncImage(
            model = request,
            imageLoader = loader,
            contentDescription = contentDescription,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            onState = { state = it },
        )
        when (state) {
            AsyncImagePainter.State.Empty, is AsyncImagePainter.State.Loading ->
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            is AsyncImagePainter.State.Error -> PhotoUnavailable()
            is AsyncImagePainter.State.Success -> Unit
        }
    }
}

@Composable
private fun PhotoUnavailable() {
    Icon(Lucide.ImageOff, stringResource(R.string.moments_photo_unavailable), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}
