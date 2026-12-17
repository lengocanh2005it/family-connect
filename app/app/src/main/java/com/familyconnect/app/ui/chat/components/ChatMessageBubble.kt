package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.ui.common.components.SyncStatusChip
import com.familyconnect.app.ui.common.components.syncStatus
import com.familyconnect.app.ui.chat.Sender
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.components.MediaImage

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val AvatarSize = 32.dp

/**
 * One message. Someone else's message sits beside an avatar column; [sender] names them on the
 * first message of a run and is null on the ones after it, which keep the column empty to stay aligned.
 */
@Composable
internal fun ChatMessageBubble(message: ChatMessage, sender: Sender?, showsAvatarColumn: Boolean, onRetry: () -> Unit, onOpenSnapshot: () -> Unit) {
    // A direct conversation has one other sender, named in the title: no avatar column to align with.
    if (message.isMine || !showsAvatarColumn) {
        val alignment = if (message.isMine) Alignment.End else Alignment.Start
        MessageBody(message, onRetry, onOpenSnapshot, Modifier.fillMaxWidth(), alignment)
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        // A placeholder name ("Former member") has no real initials, so its avatar shows "?".
        if (sender != null) AppAvatar(if (sender.known) sender.name else "?", Modifier.size(AvatarSize)) else Spacer(Modifier.width(AvatarSize))
        Column {
            sender?.let {
                Text(it.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MessageBody(message, onRetry, onOpenSnapshot, Modifier, Alignment.Start)
        }
    }
}

@Composable
private fun MessageBody(message: ChatMessage, onRetry: () -> Unit, onOpenSnapshot: () -> Unit, modifier: Modifier, alignment: Alignment.Horizontal) {
    Column(modifier, horizontalAlignment = alignment) {
        Surface(
            Modifier.widthIn(max = 290.dp),
            shape = AppShapes.card,
            color = if (message.isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = if (message.isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ) {
            val snapshot = message.location
            val mediaId = message.mediaId
            if (mediaId != null) {
                MediaImage(
                    mediaId,
                    "Photo",
                    Modifier.widthIn(max = 290.dp).heightIn(max = 290.dp).aspectRatio(4f / 3f),
                )
            } else if (snapshot == null) {
                Text(message.text, Modifier.padding(AppSpacing.medium))
            } else {
                val capturedAt = remember(snapshot.capturedAt) {
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                        .withZone(ZoneId.systemDefault()).format(Instant.parse(snapshot.capturedAt))
                }
                Column(Modifier.clickable(onClickLabel = "Open map", onClick = onOpenSnapshot).padding(AppSpacing.medium)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.MapPin, contentDescription = null)
                        Text("Shared location", style = MaterialTheme.typography.titleSmall)
                    }
                    Text("%.5f, %.5f".format(snapshot.lat, snapshot.lon))
                    Text(capturedAt, style = MaterialTheme.typography.bodySmall)
                    val accuracy = "%.0f m".format(snapshot.accuracy)
                    Text(
                        if (snapshot.accuracy > 100) "±$accuracy · Low accuracy" else "±$accuracy",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        message.status.syncStatus()?.let { status ->
            SyncStatusChip(
                status = status,
                modifier = Modifier.widthIn(max = 290.dp).padding(top = AppSpacing.tiny),
                detail = message.failureReason,
                onRetry = onRetry,
                horizontalAlignment = alignment,
            )
        }
    }
}
