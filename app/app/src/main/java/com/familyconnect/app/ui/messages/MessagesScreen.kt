package com.familyconnect.app.ui.messages

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.messages.components.MessageList
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastType
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessagesScreen(vm: MessagesViewModel, onDismiss: () -> Unit, onAdd: () -> Unit, onChat: (Conversation) -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(loadError) {
        loadError?.let { toast.show(it, AppToastType.Error, action = AppToastAction("Retry", vm::retry)) }
    }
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        MessageList(
            conversations = conversations,
            groups = groups,
            query = query,
            onGroupsChange = vm::selectGroups,
            onQueryChange = vm::updateQuery,
            onAdd = { closeAndContinue(onAdd) },
            onChat = { conversation -> closeAndContinue { onChat(conversation) } },
        )
    }
}
