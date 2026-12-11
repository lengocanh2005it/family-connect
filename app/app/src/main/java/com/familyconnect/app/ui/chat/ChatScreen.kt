package com.familyconnect.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.chat.components.ChatMessageBubble
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun ChatScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(vm) {
        vm.notices.collect { notice ->
            toast.show(notice.text, type = AppToastType.Error, action = notice.retry?.let { AppToastAction("Retry", it) })
        }
    }
    // An initial-load failure keeps the empty background and offers Retry in a toast.
    val loadError = state as? ChatUiState.Error
    DisposableEffect(loadError) {
        val shown = loadError?.let {
            val retry = AppToastAction("Retry", vm::retry).takeIf { _ -> it.canRetry }
            // Without Retry there is nothing to wait for: let it time out so it stops covering Back.
            val duration = if (it.canRetry) AppToastDuration.Indefinite else AppToastDuration.Long
            toast.show(it.message, AppToastType.Error, duration = duration, action = retry)
            toast.currentToast
        }
        // Retry (Loading) or leaving the screen removes this toast, never another screen's.
        onDispose { shown?.let(toast::dismiss) }
    }
    // No realtime yet (W3-B3): fetch the newest page whenever the screen comes back.
    LifecycleResumeEffect(vm) {
        vm.setVisible(true)
        vm.refresh()
        onPauseOrDispose { vm.setVisible(false) }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(onClick = onBack) { Icon(Lucide.ArrowLeft, "Back") }
            AppAvatar(vm.title)
            Text(vm.title, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The reason stays on screen after the toast times out (toast-usage.md: persistent issue).
            (state as? ChatUiState.Error)?.let {
                Text(
                    it.message,
                    Modifier.align(Alignment.Center).padding(AppSpacing.large),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            (state as? ChatUiState.Content)?.let { MessageTimeline(it, onLoadOlder = vm::loadOlder, onRetry = vm::retrySend) }
        }
        Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
            AppTextField(draft, vm::updateDraft, "Say hello…", Modifier.weight(1f), singleLine = false, maxLines = 4)
            AppIconButton(onClick = vm::send, enabled = draft.isNotBlank() && state is ChatUiState.Content) {
                Icon(Lucide.Send, "Send message")
            }
        }
    }
    AppLoadingOverlay(isLoading = state is ChatUiState.Loading)
}

@Composable
private fun MessageTimeline(
    content: ChatUiState.Content,
    onLoadOlder: () -> Unit,
    onRetry: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val newest = content.messages.lastOrNull()?.clientMessageId
    LaunchedEffect(newest) { if (content.messages.isNotEmpty()) listState.animateScrollToItem(content.messages.lastIndex + 1) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(AppSpacing.regular),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        item(key = "older") {
            when {
                content.loadingOlder -> Box(Modifier.fillMaxWidth()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                content.canLoadMore -> TextButton(onClick = onLoadOlder, modifier = Modifier.fillMaxWidth()) { Text("Load older messages") }
                content.messages.isEmpty() -> Text(if (content.isDirect) "No messages yet. Say hello." else "No messages yet. Say hello to your family.")
            }
        }
        itemsIndexed(content.messages, key = { _, message -> message.clientMessageId }) { index, message ->
            ChatMessageBubble(message, content.senderAt(index), showsAvatarColumn = content.showsSenders, onRetry = { onRetry(message.clientMessageId) })
        }
    }
}
