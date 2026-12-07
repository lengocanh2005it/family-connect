package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun ChatMessageBubble(message: ChatMessage, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.isMine) Alignment.End else Alignment.Start) {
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
            MessageStatus.FAILED -> TextButton(onClick = onRetry) {
                Text("Not sent. Tap to retry", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
            MessageStatus.SENT -> Unit
        }
    }
}
