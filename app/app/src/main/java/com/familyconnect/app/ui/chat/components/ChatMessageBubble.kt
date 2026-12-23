package com.familyconnect.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.HandHelping
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.chat.LEGACY_PHOTO_BODY
import com.familyconnect.app.ui.chat.LOCATION_MESSAGE_TEXT
import com.familyconnect.app.ui.chat.UNSUPPORTED_MESSAGE_TEXT
import com.familyconnect.app.ui.chat.Sender
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.LocationSnapshotRow
import com.familyconnect.app.ui.common.components.SyncStatusChip
import com.familyconnect.app.ui.common.components.syncStatus
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.moments.feed.components.MediaImage

private val AvatarSize = 32.dp
private val BubbleMaxWidth = 290.dp

/**
 * One message. Someone else's message sits beside an avatar column; [sender] names them on the
 * first message of a run and is null on the ones after it, which keep the column empty to stay aligned.
 * [placeName] names where the message's location is, once it is known.
 */
@Composable
internal fun ChatMessageBubble(
    message: ChatMessage,
    sender: Sender?,
    showsAvatarColumn: Boolean,
    onRetry: () -> Unit,
    onOpenSnapshot: () -> Unit,
    placeName: String? = null,
) {
    // A direct conversation has one other sender, named in the title: no avatar column to align with.
    if (message.isMine || !showsAvatarColumn) {
        val alignment = if (message.isMine) Alignment.End else Alignment.Start
        MessageBody(message, placeName, onRetry, onOpenSnapshot, Modifier.fillMaxWidth(), alignment)
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        // A placeholder name ("Former member") has no real initials, so its avatar shows "?".
        if (sender != null) AppAvatar(if (sender.known) sender.name.orEmpty() else "?", Modifier.size(AvatarSize)) else Spacer(Modifier.width(AvatarSize))
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
            sender?.let {
                Text(it.name ?: it.placeholder?.resolve().orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MessageBody(message, placeName, onRetry, onOpenSnapshot, Modifier, Alignment.Start)
        }
    }
}

@Composable
private fun MessageBody(
    message: ChatMessage,
    placeName: String?,
    onRetry: () -> Unit,
    onOpenSnapshot: () -> Unit,
    modifier: Modifier,
    alignment: Alignment.Horizontal,
) {
    Column(modifier, horizontalAlignment = alignment) {
        val snapshot = message.location
        val mediaId = message.mediaId
        val sharedLocation = stringResource(R.string.chat_shared_location)
        val openMap = stringResource(R.string.chat_open_map)
        if (message.isHelp) {
            HelpCard(message.text, snapshot, placeName, onOpenSnapshot)
        } else {
            Surface(
                Modifier.widthIn(max = BubbleMaxWidth),
                shape = AppShapes.card,
                color = if (message.isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = if (message.isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            ) {
                when {
                    mediaId != null -> MediaImage(
                        mediaId,
                        stringResource(R.string.chat_photo_content_description),
                        Modifier.widthIn(max = BubbleMaxWidth).heightIn(max = BubbleMaxWidth).aspectRatio(4f / 3f),
                    )
                    snapshot != null -> LocationSnapshotRow(
                        snapshot,
                        placeName ?: sharedLocation,
                        Modifier.clickable(onClickLabel = openMap, role = Role.Button, onClick = onOpenSnapshot).padding(AppSpacing.medium),
                        opensMap = true,
                    )
                    else -> Text(message.text.localizedChatBody(sharedLocation), Modifier.padding(AppSpacing.medium))
                }
            }
        }
        message.status.syncStatus()?.let { status ->
            SyncStatusChip(
                status = status,
                modifier = Modifier.widthIn(max = BubbleMaxWidth).padding(top = AppSpacing.tiny),
                detail = message.failureReason,
                onRetry = onRetry,
                horizontalAlignment = alignment,
            )
        }
    }
}

/** A request for help looks the same whoever sent it, so it stands out from the messages around it. */
@Composable
private fun HelpCard(text: String, snapshot: LocationSnapshotDto?, placeName: String?, onOpenSnapshot: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val sharedLocation = stringResource(R.string.chat_shared_location)
    val openMap = stringResource(R.string.chat_open_map)
    Surface(
        Modifier.width(BubbleMaxWidth),
        shape = AppShapes.card,
        color = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.secondaryContainer)
                    .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                Icon(Lucide.HandHelping, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSecondaryContainer)
                Text(
                    stringResource(R.string.chat_help_request),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                )
            }
            Text(
                text,
                Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (snapshot != null) {
                Surface(
                    onClick = onOpenSnapshot,
                    modifier = Modifier
                        .padding(start = AppSpacing.medium, end = AppSpacing.medium, bottom = AppSpacing.medium)
                        .semantics { onClick(label = openMap, action = null) },
                    shape = AppShapes.small,
                    color = colors.surfaceContainerLow,
                ) {
                    LocationSnapshotRow(snapshot, placeName ?: sharedLocation, Modifier.padding(AppSpacing.small), opensMap = true)
                }
            }
        }
    }
}

@Composable
private fun String.localizedChatBody(sharedLocation: String): String = when (this) {
    LEGACY_PHOTO_BODY -> stringResource(R.string.chat_photo_message)
    LOCATION_MESSAGE_TEXT, "Shared a location" -> sharedLocation
    UNSUPPORTED_MESSAGE_TEXT -> stringResource(R.string.chat_unsupported_message)
    else -> this
}

@Preview(showBackground = true)
@Composable
private fun HelpMessagePreview() {
    val location = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-18T09:00:00Z")
    val help = ChatMessage(null, "1", "Please pick me up", true, null, MessageStatus.QUEUED, "me", location = location, isHelp = true)
    FamilyConnectTheme {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            ChatMessageBubble(help, null, true, {}, {}, placeName = "Nguyen Hue, Ben Nghe, District 1")
            ChatMessageBubble(help.copy(isMine = false, status = MessageStatus.SENT, location = null), Sender("Huy", true), true, {}, {})
            ChatMessageBubble(help.copy(isHelp = false, status = MessageStatus.SENT), null, true, {}, {}, placeName = "Ben Nghe, District 1")
        }
    }
}
