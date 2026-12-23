package com.familyconnect.app.ui.moments.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.familyconnect.app.ui.common.model.resolve
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.CAPTION_MAX_LENGTH
import com.familyconnect.app.ui.moments.feed.components.MediaImage
import com.familyconnect.app.ui.moments.feed.components.relativeTime
import com.familyconnect.app.ui.moments.show

@Composable
internal fun EditMomentScreen(vm: EditMomentViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    val context = LocalContext.current
    var closed by remember { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is EditMomentEvent.Show -> toast.show(context, event.message)
                is EditMomentEvent.Close -> if (!closed) {
                    closed = true
                    event.message?.let { toast.show(context, it) }
                    onBack()
                }
            }
        }
    }

    val editing = state as? EditMomentUiState.Editing
    val hasChanges = editing?.hasChanges == true
    val saving = editing?.saving == true
    fun leave() {
        when {
            saving -> Unit
            hasChanges -> confirmDiscard = true
            else -> onBack()
        }
    }
    BackHandler(enabled = hasChanges || saving) { leave() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        AppHeader("Edit moment", onBack = ::leave, actions = {
            AppButton(
                text = "Save",
                onClick = vm::save,
                style = AppButtonStyle.Text,
                size = AppButtonSize.Small,
                enabled = editing?.canSave == true,
                isLoading = editing?.saving == true,
            )
        })
        if (editing == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val current = state
                if (current is EditMomentUiState.Failed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(current.message.resolve())
                        TextButton(onClick = vm::retry) { Text("Retry") }
                    }
                } else if (current == EditMomentUiState.Loading) CircularProgressIndicator()
            }
            return@Column
        }
        val moment = editing.moment

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                val mediaIds = moment.mediaIds
                when {
                    mediaIds.size > 1 -> EditPhotoRow(mediaIds)
                    else -> Box(Modifier.fillMaxWidth().aspectRatio(PHOTO_ASPECT_RATIO).clip(AppShapes.card)) {
                        MediaImage(mediaIds.firstOrNull(), contentDescription = "Photo of this moment", modifier = Modifier.fillMaxSize())
                    }
                }
                Text(
                    if (mediaIds.size > 1) "${mediaIds.size} photos · Photos can't be changed after posting."
                    else "Photos can't be changed after posting.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
                AppTextField(
                    editing.caption,
                    vm::updateCaption,
                    "Add a caption…",
                    Modifier.fillMaxWidth(),
                    enabled = !editing.saving,
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                )
                if (editing.caption.length >= CAPTION_COUNTER_FROM) {
                    Text(
                        "${editing.caption.length}/$CAPTION_MAX_LENGTH",
                        Modifier.align(Alignment.End),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            moment.place?.let { place ->
                PlaceSection(
                    place = place,
                    removed = editing.removePlace,
                    enabled = !editing.saving,
                    onRemove = vm::removePlace,
                    onUndo = vm::undoRemovePlace,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Clock, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Posted ${relativeTime(context, moment.momentAt)}",
                    Modifier.padding(start = AppSpacing.small),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDiscard) {
        AppDialog(
            title = "Discard changes?",
            text = "Your edits to this moment won't be saved.",
            confirmText = "Discard",
            onConfirm = { confirmDiscard = false; onBack() },
            onDismissRequest = { confirmDiscard = false },
            dismissText = "Keep editing",
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun PlaceSection(place: MomentPlace, removed: Boolean, enabled: Boolean, onRemove: () -> Unit, onUndo: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = AppShapes.card, color = colors.surfaceContainerLowest) {
        Row(
            Modifier.padding(start = AppSpacing.medium, end = AppSpacing.tiny, top = AppSpacing.medium, bottom = AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            Box(
                Modifier.size(40.dp).background(if (removed) colors.surfaceContainer else colors.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Lucide.MapPin,
                    null,
                    Modifier.size(20.dp),
                    tint = if (removed) colors.onSurfaceVariant else colors.onSecondaryContainer,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    place.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (removed) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (removed) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (removed) "Removed when you save" else "Place",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (removed) {
                TextButton(onClick = onUndo, enabled = enabled) { Text("Undo") }
            } else {
                TextButton(onClick = onRemove, enabled = enabled) { Text("Remove", color = if (enabled) colors.error else colors.onSurfaceVariant) }
            }
        }
    }
}

private const val PHOTO_ASPECT_RATIO = 4f / 5f
private const val CAPTION_COUNTER_FROM = 450

@Composable
private fun EditPhotoRow(mediaIds: List<String>) {
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val itemWidth = maxWidth * .9f
        LazyRow(
            state = list,
            flingBehavior = rememberSnapFlingBehavior(list),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
        ) {
            itemsIndexed(mediaIds, key = { _, id -> id }) { index, mediaId ->
                MediaImage(
                    mediaId,
                    contentDescription = "Photo ${index + 1} of ${mediaIds.size}",
                    modifier = Modifier.width(itemWidth).aspectRatio(PHOTO_ASPECT_RATIO).clip(AppShapes.card)
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                )
            }
        }
    }
}
