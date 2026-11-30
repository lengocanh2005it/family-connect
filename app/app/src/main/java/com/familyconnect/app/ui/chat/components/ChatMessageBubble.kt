package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
 */
@Composable
internal fun ChatMessageBubble(message: ChatMessage, onOpenLocation: (lat: Double, lon: Double) -> Unit = { _, _ -> }) {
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
                // TODO(#32): show the photo once media storage exists.
                ChatContent.Photo -> Text(ChatBubbleText.PHOTO, padding, fontStyle = FontStyle.Italic)
                ChatContent.Unsupported -> Text(ChatBubbleText.UNSUPPORTED, padding, fontStyle = FontStyle.Italic)
            }
        }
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
    const val UNSUPPORTED = "Unsupported message"
    private val time = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)

    /** Latitude and longitude rounded to 4 decimals (about 11 m). */
    fun coordinates(location: ChatLocation): String = String.format(Locale.US, "%.4f, %.4f", location.lat, location.lon)

    fun accuracy(location: ChatLocation): String = "±${location.accuracyMeters.roundToLong()} m"

    /** When the device took the fix, in [zone]. It can be old: the card shows the time, not "now". */
    fun capturedAt(location: ChatLocation, zone: ZoneId): String = "Captured ${time.format(location.capturedAt.atZone(zone))}"
}
