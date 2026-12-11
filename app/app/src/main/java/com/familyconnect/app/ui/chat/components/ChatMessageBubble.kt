package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.chat.Sender
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

private val AvatarSize = 32.dp

/**
 * One message. Someone else's message sits beside an avatar column; [sender] names them on the
 * first message of a run and is null on the ones after it, which keep the column empty to stay aligned.
 */
@Composable
internal fun ChatMessageBubble(message: ChatMessage, sender: Sender?, showsAvatarColumn: Boolean, onRetry: () -> Unit) {
    // A direct conversation has one other sender, named in the title: no avatar column to align with.
    if (message.isMine || !showsAvatarColumn) {
        val alignment = if (message.isMine) Alignment.End else Alignment.Start
        MessageBody(message, onRetry, Modifier.fillMaxWidth(), alignment)
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        // A placeholder name ("Former member") has no real initials, so its avatar shows "?".
        if (sender != null) AppAvatar(if (sender.known) sender.name else "?", Modifier.size(AvatarSize)) else Spacer(Modifier.width(AvatarSize))
        Column {
            sender?.let {
                Text(it.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MessageBody(message, onRetry, Modifier, Alignment.Start)
        }
    }
}

@Composable
private fun MessageBody(message: ChatMessage, onRetry: () -> Unit, modifier: Modifier, alignment: Alignment.Horizontal) {
    Column(modifier, horizontalAlignment = alignment) {
        Surface(
            Modifier.widthIn(max = 290.dp),
            shape = AppShapes.card,
            color = if (message.isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = if (message.isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ) {
            Text(message.text, Modifier.padding(AppSpacing.medium))
        }
        when (message.status) {
            MessageStatus.PENDING -> Text("Sending…", style = MaterialTheme.typography.labelSmall)
            MessageStatus.QUEUED -> Text("Waiting for connection…", style = MaterialTheme.typography.labelSmall)
            MessageStatus.FAILED -> TextButton(onClick = onRetry) {
                Text(message.failureReason ?: "Not sent. Tap to retry", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
            MessageStatus.SENT -> Unit
        }
    }
}
