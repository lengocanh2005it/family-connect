package com.familyconnect.app.ui.moments

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.chat.thread.PhotoLoad
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.theme.AppShapes
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Loads moment photos once each, through the authenticated client. A failed photo can be retried. */
internal class PhotoLoader(private val scope: CoroutineScope, private val fetch: suspend (String) -> ApiResult<ByteArray>) {
    private val _photos = MutableStateFlow<Map<String, PhotoLoad>>(emptyMap())
    val photos = _photos.asStateFlow()

    fun load(mediaId: String) {
        val current = _photos.value[mediaId]
        if (current != null && current != PhotoLoad.Failed) return
        _photos.update { it + (mediaId to PhotoLoad.Loading) }
        scope.launch {
            val loaded = when (val result = fetch(mediaId)) {
                is ApiResult.Success -> PhotoLoad.Loaded(result.value)
                is ApiResult.Failure -> PhotoLoad.Failed
            }
            _photos.update { it + (mediaId to loaded) }
        }
    }
}

/** Shows one photo; a broken or deleted photo (404) shows a tap-to-retry label instead. */
@Composable
internal fun MomentPhoto(mediaId: String, photo: PhotoLoad?, onLoad: (String) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(mediaId) { onLoad(mediaId) }
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        val bytes = (photo as? PhotoLoad.Loaded)?.bytes
        value = bytes?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    }
    val frame = modifier.fillMaxWidth().height(260.dp).clip(AppShapes.small)
    val shown = bitmap
    when {
        shown != null -> Image(shown, "Moment photo", frame, contentScale = ContentScale.Crop)
        photo == PhotoLoad.Failed -> Surface(
            frame.clickable(onClickLabel = "Load photo", role = Role.Button) { onLoad(mediaId) },
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) { Box(contentAlignment = Alignment.Center) { Text("Photo not available. Tap to retry") } }
        else -> Box(frame, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

/** ISO-8601 from the API to a short local date and time; the raw text if it does not parse. */
internal fun displayTime(iso: String): String =
    runCatching { Instant.parse(iso).toDisplayDateTime() }.getOrDefault(iso)
