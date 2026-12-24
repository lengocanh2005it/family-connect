package com.familyconnect.app.ui.messages

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.R
import com.familyconnect.app.ui.messages.components.MessageList
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppToastHost
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.resolve
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessagesScreen(vm: MessagesViewModel, onDismiss: () -> Unit, onCreateOrJoin: () -> Unit, onChat: (Conversation) -> Unit) {
    val query by vm.query.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val load by vm.load.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val retryLabel = stringResource(R.string.chat_retry)
    LaunchedEffect(vm) { vm.onSheetShown() }
    // The sheet is its own window, so a toast on the app's root host would sit behind it.
    val toast = rememberAppToastState()
    LaunchedEffect(load, retryLabel) {
        toast.dismiss()
        (load as? MessagesLoad.Error)?.let {
            toast.show(it.message.resolve(context), AppToastType.Error, duration = AppToastDuration.Indefinite, action = AppToastAction(retryLabel, vm::retry))
        }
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
        Box {
            MessageList(
                conversations = conversations,
                noFamily = load == MessagesLoad.NoFamily,
                query = query,
                onQueryChange = vm::updateQuery,
                onCreateOrJoin = { closeAndContinue(onCreateOrJoin) },
                onChat = { conversation -> closeAndContinue { onChat(conversation) } },
            )
            AppToastHost(toast, Modifier.align(Alignment.TopCenter))
        }
        // Composed inside the sheet so the overlay's window opens above it.
        AppLoadingOverlay(isLoading = load is MessagesLoad.Loading)
    }
}
