package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.familyconnect.app.ui.chat.thread.ChatItem
import com.familyconnect.app.ui.chat.thread.DeliveryStatus
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

/** The chip under a message the server has not stored yet (F21: every action shows its state). */
internal object DeliveryText {
    const val PENDING = "Sending…"

    /** Null for a stored message. [error] is the outbox error code of a failed one. */
    fun of(status: DeliveryStatus, error: String?): String? = when (status) {
        DeliveryStatus.Sent -> null
        DeliveryStatus.Pending -> PENDING
        DeliveryStatus.Failed -> when (error) {
            "PHOTO_MISSING" -> "Not sent · the photo is no longer on this phone"
            "NOT_FOUND", "HTTP_404", "FORBIDDEN", "HTTP_403" -> "Not sent · you can no longer post here"
            "APP_UPDATE_REQUIRED" -> "Not sent · update the app"
            else -> "Not sent"
        }
    }
}

/** "Sending…", or a failed chip with Retry (same clientMessageId) and Discard. */
@Composable
internal fun DeliveryChip(item: ChatItem, onRetry: () -> Unit, onDiscard: () -> Unit) {
    val text = DeliveryText.of(item.status, item.error) ?: return
    val failed = item.status == DeliveryStatus.Failed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
        Text(
            text,
            Modifier
                .background(
                    if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    AppShapes.pill,
                )
                .padding(horizontal = AppSpacing.small, vertical = AppSpacing.tiny),
            color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
        )
        if (failed) {
            AppButton("Retry", onRetry, style = AppButtonStyle.Text)
            AppButton("Discard", onDiscard, style = AppButtonStyle.Text)
        }
    }
}
