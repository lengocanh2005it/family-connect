package com.familyconnect.app.ui.messages

import com.familyconnect.app.ui.common.offline.OfflineBanner
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.realtime.FollowRealtimeEffect
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.messages.components.MessageList
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessagesScreen(vm: MessagesViewModel, onDismiss: () -> Unit, onCreateOrJoin: () -> Unit, onChat: (OpenChat) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }

    fun closeAndContinue(action: () -> Unit) {
        if (isClosing) return
        isClosing = true
        scope.launch {
            try {
                sheetState.hide()
                if (!sheetState.isVisible) action()
            } finally {
                isClosing = false
            }
        }
    }

    LaunchedEffect(vm) { vm.load() }
    FollowRealtimeEffect(vm) { vm.followRealtime() }
    LaunchedEffect(vm) { vm.openChat.collect { chat -> closeAndContinue { onChat(chat) } } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Text("Messages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OfflineBanner()
            when (val current = state) {
                MessagesUiState.Loading -> Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is MessagesUiState.Failed -> Notice(current.error.messagesText(), "Try again", vm::load)
                MessagesUiState.NoFamily -> Notice(
                    "Chat opens once you are in a family. Create one or join with an invite.",
                    "Create or join a family",
                ) { closeAndContinue(onCreateOrJoin) }
                is MessagesUiState.Ready -> MessageList(current, vm::selectFamily, vm::openGroup, vm::openDirect, vm::startDirect)
            }
        }
    }
}

@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = AppSpacing.large),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        AppButton(action, onAction)
    }
}

private fun ApiError.messagesText(): String = when (this) {
    is ApiError.RateLimited -> friendlyMessage()
    ApiError.Network -> "Cannot reach the server. Check your connection and try again."
    else -> "Unable to load your conversations."
}
