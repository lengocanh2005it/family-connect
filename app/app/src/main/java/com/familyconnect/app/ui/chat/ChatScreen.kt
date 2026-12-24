package com.familyconnect.app.ui.chat

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.R
import com.familyconnect.app.ui.chat.components.ChatMessageBubble
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.components.OfflineBanner
import com.familyconnect.app.ui.common.components.rememberTapHaptic
import com.familyconnect.app.ui.common.formatting.accuracyLabel
import com.familyconnect.app.ui.common.formatting.capturedLabel
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.components.CaptureMiniMap
import com.familyconnect.app.ui.moments.capture.components.rememberPlaceName
import com.familyconnect.app.ui.moments.capture.components.toFix

@Composable
internal fun ChatScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    val context = LocalContext.current
    val retryLabel = stringResource(R.string.chat_retry)
    val title = vm.title.resolve()
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        vm.sendSnapshot(when {
            grants[ACCESS_FINE_LOCATION] == true -> true
            grants[ACCESS_COARSE_LOCATION] == true -> false
            else -> null
        })
    }
    // The Photo Picker needs no storage permission.
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.sendPhoto(it.toString()) }
    }
    LaunchedEffect(vm, retryLabel) {
        vm.notices.collect { notice ->
            toast.show(notice.text.resolve(context), type = AppToastType.Error, action = notice.retry?.let { AppToastAction(retryLabel, it) })
        }
    }
    // An initial-load failure keeps the empty background and offers Retry in a toast.
    val loadError = state as? ChatUiState.Error
    val loadErrorMessage = loadError?.message?.resolve(context)
    DisposableEffect(loadError, loadErrorMessage, retryLabel) {
        val shown = loadError?.let {
            val retry = AppToastAction(retryLabel, vm::retry).takeIf { _ -> it.canRetry }
            // Without Retry there is nothing to wait for: let it time out so it stops covering Back.
            val duration = if (it.canRetry) AppToastDuration.Indefinite else AppToastDuration.Long
            toast.show(loadErrorMessage.orEmpty(), AppToastType.Error, duration = duration, action = retry)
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
            AppIconButton(onClick = onBack) { Icon(Lucide.ArrowLeft, stringResource(R.string.chat_back)) }
            AppAvatar(title, userId = vm.peerUserId)
            Text(title, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider()
        OfflineBanner(Modifier.padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The reason stays on screen after the toast times out (toast-usage.md: persistent issue).
            (state as? ChatUiState.Error)?.let {
                Text(
                    it.message.resolve(),
                    Modifier.align(Alignment.Center).padding(AppSpacing.large),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            (state as? ChatUiState.Content)?.let {
                MessageTimeline(it, onLoadOlder = vm::loadOlder, onRetry = vm::retrySend, onOpenSnapshot = vm::openSnapshot)
            }
        }
        Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
            AppTextField(draft, vm::updateDraft, stringResource(R.string.chat_say_hello), Modifier.weight(1f), singleLine = false, maxLines = 4)
            (state as? ChatUiState.Content)?.let { content ->
                AppIconButton(enabled = !content.sendingPhoto, onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    if (content.sendingPhoto) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else Icon(Lucide.Image, stringResource(R.string.chat_send_photo))
                }
            }
            (state as? ChatUiState.Content)?.takeUnless { it.isDirect }?.let { content ->
                AppIconButton(enabled = !content.capturingSnapshot, onClick = {
                    when {
                        ContextCompat.checkSelfPermission(context, ACCESS_FINE_LOCATION) == PERMISSION_GRANTED -> vm.sendSnapshot(true)
                        ContextCompat.checkSelfPermission(context, ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED -> vm.sendSnapshot(false)
                        else -> locationPermission.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
                    }
                }) {
                    if (content.capturingSnapshot) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else Icon(Lucide.MapPin, stringResource(R.string.chat_share_current_location))
                }
            }
            val haptic = rememberTapHaptic()
            AppIconButton(onClick = { haptic(); vm.send() }, enabled = draft.isNotBlank() && state is ChatUiState.Content) {
                Icon(Lucide.Send, stringResource(R.string.chat_send_message))
            }
        }
    }
    (state as? ChatUiState.Content)?.mapSnapshot?.let { snapshot ->
        val placeName by rememberPlaceName(snapshot)
        AlertDialog(
            onDismissRequest = vm::closeSnapshot,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            title = { Text(placeName ?: stringResource(R.string.chat_shared_location), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    CaptureMiniMap(snapshot.toFix(), Modifier.fillMaxWidth().height(300.dp), showStaticPin = true)
                    Text("${snapshot.capturedLabel().resolve()}\n${snapshot.accuracyLabel().resolve()}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { AppButton(stringResource(R.string.chat_close), vm::closeSnapshot) },
        )
    }
    AppLoadingOverlay(isLoading = state is ChatUiState.Loading)
}

@Composable
private fun MessageTimeline(
    content: ChatUiState.Content,
    onLoadOlder: () -> Unit,
    onRetry: (String) -> Unit,
    onOpenSnapshot: (String) -> Unit,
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
                content.canLoadMore -> TextButton(onClick = onLoadOlder, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.chat_load_older_messages))
                }
                content.messages.isEmpty() -> Text(
                    stringResource(if (content.isDirect) R.string.chat_empty_direct else R.string.chat_empty_family),
                    Modifier.fillMaxWidth().padding(AppSpacing.large),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        itemsIndexed(content.messages, key = { _, message -> message.clientMessageId }) { index, message ->
            ChatMessageBubble(
                message, content.senderAt(index), showsAvatarColumn = content.showsSenders,
                onRetry = { onRetry(message.clientMessageId) },
                onOpenSnapshot = { onOpenSnapshot(message.clientMessageId) },
                placeName = message.location?.let { rememberPlaceName(it).value },
            )
        }
    }
}
