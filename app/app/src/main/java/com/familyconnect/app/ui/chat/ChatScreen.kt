package com.familyconnect.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.chat.components.ChatMessageBubble
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun ChatScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val chat = vm.conversation ?: return
    val draft by vm.draft.collectAsStateWithLifecycle()
    val messages = vm.messages
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(onClick = onBack) { Icon(Lucide.ArrowLeft, "Back") }
            AppAvatar(chat.name)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(chat.name, style = MaterialTheme.typography.titleMedium)
                Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            if (messages.isEmpty()) item { Text("Lorem ipsum dolor sit amet.") }
            items(messages) { message ->
                ChatMessageBubble(message)
            }
        }
        Text("Lorem ipsum dolor sit amet.", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
            AppTextField(draft, vm::updateDraft, "Say hello…", Modifier.weight(1f), singleLine = false, maxLines = 4)
            AppIconButton(onClick = {}, enabled = false) { Icon(Lucide.Send, "Send message") }
        }
    }
}
