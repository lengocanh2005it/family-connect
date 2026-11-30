package com.familyconnect.app.ui.chat.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.familyconnect.app.ui.chat.thread.PhotoLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * One chat message. [onOpenLocation] is called with the coordinates of a tapped location card.
 * TODO(#42): the map preview (W3-T5) passes its handler here; until then tapping does nothing.
 * A photo shows [photo] and asks for it with [onLoadPhoto] (through the authenticated client).
 */
@Composable
internal fun ChatMessageBubble(
    message: ChatMessage,
    onOpenLocation: (lat: Double, lon: Double) -> Unit = { _, _ -> },
    photo: PhotoLoad? = null,
    onLoadPhoto: (mediaId: String) -> Unit = {},
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.isMine) Arrangement.End else Arrangement.Start) {
        val content = message.content
        val open = (content as? ChatContent.Location)?.location?.let { location ->
            Modifier.clickable(onClickLabel = "Open location", role = Role.Button) { onOpenLocation(location.lat, location.lon) }
        } ?: Modifier
        Surface(Modifier.widthIn(max = 290.dp).then(open), shape = AppShapes.card, color = if (message.isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = if (message.isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) {
            val padding = Modifier.padding(AppSpacing.medium)
            when (content) {
                is ChatContent.Text -> Text(content.body, padding)
                is ChatContent.Location -> LocationCard(content.location, padding)
                is ChatContent.Photo -> ChatPhoto(content.mediaId, photo, onLoadPhoto, padding)
                ChatContent.Unsupported -> Text(ChatBubbleText.UNSUPPORTED, padding, fontStyle = FontStyle.Italic)
            }
        }
    }
}

@Composable
private fun ChatPhoto(mediaId: String?, photo: PhotoLoad?, onLoad: (String) -> Unit, modifier: Modifier = Modifier) {
    if (mediaId != null) LaunchedEffect(mediaId) { onLoad(mediaId) }
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        val bytes = (photo as? PhotoLoad.Loaded)?.bytes
        value = bytes?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    }
    val shown = bitmap
    when {
        shown != null -> Image(shown, ChatBubbleText.PHOTO, Modifier.heightIn(max = 320.dp), contentScale = ContentScale.Fit)
        mediaId == null -> Text(ChatBubbleText.PHOTO_UPLOADING, modifier, fontStyle = FontStyle.Italic)
        photo == PhotoLoad.Failed -> Text(
            ChatBubbleText.PHOTO_FAILED,
            Modifier.clickable(onClickLabel = "Load photo", role = Role.Button) { onLoad(mediaId) }.then(modifier),
            fontStyle = FontStyle.Italic,
        )
        else -> Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
private fun LocationCard(location: ChatLocation, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        Text(ChatBubbleText.LABEL, style = MaterialTheme.typography.titleSmall)
        Text(ChatBubbleText.coordinates(location), style = MaterialTheme.typography.bodyMedium)
        Text(
            "${ChatBubbleText.accuracy(location)} · ${ChatBubbleText.capturedAt(location, ZoneId.systemDefault())}",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** The text of location cards and placeholder bubbles, kept apart from Compose so it is unit tested. */
internal object ChatBubbleText {
    const val LABEL = "Shared location"
    const val PHOTO = "Photo"
    const val PHOTO_UPLOADING = "Uploading photo…"
    const val PHOTO_FAILED = "Photo not loaded. Tap to retry"
    const val UNSUPPORTED = "Unsupported message"
    private val time = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)

    /** Latitude and longitude rounded to 4 decimals (about 11 m). */
    fun coordinates(location: ChatLocation): String = String.format(Locale.US, "%.4f, %.4f", location.lat, location.lon)

    fun accuracy(location: ChatLocation): String = "±${location.accuracyMeters.roundToLong()} m"

    /** When the device took the fix, in [zone]. It can be old: the card shows the time, not "now". */
    fun capturedAt(location: ChatLocation, zone: ZoneId): String = "Captured ${time.format(location.capturedAt.atZone(zone))}"
}
