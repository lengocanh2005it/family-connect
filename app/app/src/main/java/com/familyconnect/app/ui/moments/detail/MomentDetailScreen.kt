package com.familyconnect.app.ui.moments.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.offline.OfflineBanner
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.MomentPhoto
import com.familyconnect.app.ui.moments.ReactionBar
import com.familyconnect.app.ui.moments.displayTime
import com.familyconnect.app.ui.moments.feed.Message
import com.familyconnect.app.ui.moments.feed.MomentHeader
import com.familyconnect.app.ui.moments.feed.feedMessage

@Composable
internal fun MomentDetailScreen(vm: MomentDetailViewModel, onBack: () -> Unit, onEdit: (familyId: String, momentId: String) -> Unit = { _, _ -> }) {
    val state by vm.state.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.notices.collect { toast.show(it) } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        val ready = state as? MomentDetailUiState.Ready
        AppHeader("Moment", onBack, actions = {
            if (ready?.isMine == true) {
                AppIconButton(onClick = { onEdit(ready.context.familyId, ready.moment.id) }) { Icon(Lucide.Pencil, "Edit moment") }
                AppIconButton(onClick = { confirmDelete = true }) { Icon(Lucide.Trash2, "Delete moment") }
            }
        })
        OfflineBanner(ready?.savedAt)
        when (val current = state) {
            MomentDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            MomentDetailUiState.Gone -> Message("This moment was deleted or is not available.") { AppButton("Back", onBack) }
            is MomentDetailUiState.Failed -> Message(current.error.feedMessage()) { AppButton("Try again", vm::load) }
            is MomentDetailUiState.Ready -> {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    item { MomentHeader(current.context.names[current.moment.authorId] ?: "Former member", current.moment) }
                    items(current.moment.mediaIds, key = { it }) { MomentPhoto(it, photos[it], vm::loadPhoto) }
                    current.moment.caption?.let { item { Text(it, style = MaterialTheme.typography.bodyLarge) } }
                    item { ReactionBar(current.moment.reactions, vm::react) }
                    item { HorizontalDivider(); Text("Comments", style = MaterialTheme.typography.titleMedium) }
                    if (current.comments.isEmpty()) item { Text("No comments yet.") }
                    items(current.comments, key = { it.requestId ?: it.comment.id }) { row ->
                        Comment(row, current.context.names[row.comment.authorId] ?: "Former member", row.comment.authorId == current.context.myUserId, vm)
                    }
                    if (current.nextCursor != null) item {
                        AppButton("Show more comments", vm::loadMore, style = AppButtonStyle.Text, isLoading = current.loadingMore)
                    }
                }
                if (current.editingId != null) AppButton("Cancel edit", vm::cancelEdit, style = AppButtonStyle.Text)
                val sendable = draft.isNotBlank() && draft.trim().length <= MomentDetailViewModel.MAX_COMMENT
                Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
                    AppTextField(draft, vm::updateDraft, if (current.editingId != null) "Edit your comment" else "Write a comment", Modifier.weight(1f), singleLine = false, maxLines = 4)
                    AppIconButton(onClick = vm::send, enabled = sendable) { Icon(Lucide.Send, "Send comment") }
                }
            }
        }
    }
    if (confirmDelete) AppConfirmationDialog(
        title = "Delete this moment?",
        text = "It leaves the feed for everyone, with its photos.",
        confirmText = "Delete",
        onConfirm = { confirmDelete = false; vm.deleteMoment() },
        onDismissRequest = { confirmDelete = false },
        destructive = true,
    )
}

@Composable
private fun Comment(row: CommentRow, author: String, mine: Boolean, vm: MomentDetailViewModel) {
    Column {
        Text(author, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Text(row.comment.body)
        val edited = if (row.comment.updatedAt != row.comment.createdAt) " · edited" else ""
        when (row.status) {
            CommentStatus.Pending -> Text("Sending…", style = MaterialTheme.typography.labelSmall)
            CommentStatus.Failed -> Row {
                AppButton("Not sent. Retry", { row.requestId?.let(vm::retry) }, style = AppButtonStyle.Text)
                AppButton("Discard", { row.requestId?.let(vm::discard) }, style = AppButtonStyle.Text)
            }
            CommentStatus.Sent -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(displayTime(row.comment.createdAt) + edited, style = MaterialTheme.typography.labelSmall)
                if (mine) {
                    AppButton("Edit", { vm.startEdit(row.comment.id) }, style = AppButtonStyle.Text)
                    AppButton("Delete", { vm.deleteComment(row.comment.id) }, style = AppButtonStyle.Text)
                }
            }
        }
    }
}
