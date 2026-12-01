package com.familyconnect.app.ui.chat.thread

import com.familyconnect.app.ui.common.offline.OfflineBanner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.composables.icons.lucide.Image
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.realtime.FollowRealtimeEffect
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Send
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.ui.chat.components.ChatMessageBubble
import com.familyconnect.app.ui.chat.components.DeliveryChip
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing

/** [onOpenLocation] opens a tapped location card on the family map (W3-T5, T09). */
@Composable
internal fun ChatThreadScreen(
    vm: ChatThreadViewModel,
    onBack: () -> Unit,
    onOpenLocation: (lat: Double, lon: Double) -> Unit = { _, _ -> },
    snapshotVm: LocationSnapshotViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Android Photo Picker: no broad photo permission needed (06-technical-architecture.md).
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val jpeg = withContext(Dispatchers.IO) { runCatching { ChatPhotoEncoder.encode(context.contentResolver, uri) }.getOrNull() }
            if (jpeg != null) vm.sendPhoto(jpeg)
        }
    }
    FollowRealtimeEffect(vm) { vm.followRealtime() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        AppHeader(vm.title, onBack)
        OfflineBanner((state as? ChatThreadUiState.Ready)?.savedAt)
        when (val current = state) {
            ChatThreadUiState.Loading -> AppLoadingOverlay(isLoading = true)
            is ChatThreadUiState.Failed -> Column(
                Modifier.fillMaxSize().padding(AppSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(current.error.chatMessage(), style = MaterialTheme.typography.bodyLarge)
                AppButton("Try again", vm::load)
            }
            is ChatThreadUiState.Ready -> {
                Messages(current, photos, vm, onOpenLocation, Modifier.weight(1f))
                val sendable = draft.isNotBlank() && draft.trim().length <= ChatThreadViewModel.MAX_BODY
                Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Lucide.Image, "Send a photo")
                    }
                    ShareLocationAction(snapshotVm) { vm.sendLocation(it.lat, it.lon, it.accuracyMeters, it.capturedAt) }
                    AppTextField(draft, vm::updateDraft, "Write a message", Modifier.weight(1f), singleLine = false, maxLines = 4)
                    AppIconButton(onClick = vm::send, enabled = sendable) { Icon(Lucide.Send, "Send message") }
                }
            }
        }
    }
}

@Composable
private fun Messages(state: ChatThreadUiState.Ready, photos: Map<String, PhotoLoad>, vm: ChatThreadViewModel, onOpenLocation: (Double, Double) -> Unit, modifier: Modifier) {
    // reverseLayout keeps the newest message at the bottom and in view.
    LazyColumn(
        modifier.fillMaxWidth(),
        reverseLayout = true,
        contentPadding = PaddingValues(AppSpacing.regular),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        val rows = state.messages.zip(state.senderLabels).asReversed()
        items(rows, key = { (item, _) -> "${item.senderId}:${item.clientMessageId}" }) { (item, senderLabel) ->
            // Unique: the server is idempotent on (sender, clientMessageId).
            val mine = item.senderId == state.myUserId
            Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start, modifier = Modifier.fillMaxWidth()) {
                // Group chats only: who wrote the first bubble of each run.
                if (senderLabel != null) {
                    Text(
                        senderLabel,
                        Modifier.padding(start = AppSpacing.small, bottom = AppSpacing.small),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                val photo = (item.content as? ChatContent.Photo)?.mediaId?.let(photos::get)
                ChatMessageBubble(ChatMessage(state.conversationId, item.content, mine), onOpenLocation, photo, vm::loadPhoto)
                when (item.status) {
                    DeliveryStatus.Sent -> Unit
                    else -> DeliveryChip(item, onRetry = { vm.retry(item.clientMessageId) }, onDiscard = { vm.discard(item.clientMessageId) })
                }
            }
        }
        if (state.messages.isEmpty() && state.olderCursor == null) item { Text("No messages yet. Say hello!") }
        if (state.olderCursor != null) item {
            AppButton(
                if (state.olderFailed) "Could not load. Try again" else "Load older messages",
                vm::loadOlder,
                style = AppButtonStyle.Text,
                isLoading = state.loadingOlder,
            )
        }
    }
}

private fun ApiError.chatMessage(): String = when (this) {
    is ApiError.RateLimited -> friendlyMessage()
    ApiError.Network -> "Cannot reach the server. Check your connection and try again."
    is ApiError.Unexpected -> if (status == 404) "This conversation is not available." else "Unable to open the chat."
    else -> "Unable to open the chat."
}
