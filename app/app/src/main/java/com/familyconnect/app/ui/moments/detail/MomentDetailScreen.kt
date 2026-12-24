package com.familyconnect.app.ui.moments.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.ui.common.model.resolve
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.components.rememberTapHaptic
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
import com.familyconnect.app.ui.moments.COMMENT_MAX_LENGTH
import com.familyconnect.app.ui.moments.show
import com.familyconnect.app.ui.moments.feed.components.MomentActions
import com.familyconnect.app.ui.moments.feed.components.MomentCaption
import com.familyconnect.app.ui.moments.feed.components.MomentHeader
import com.familyconnect.app.ui.moments.feed.components.MomentMenu
import com.familyconnect.app.ui.moments.feed.components.MomentMenuItem
import com.familyconnect.app.ui.moments.feed.components.MomentOwnerActions
import com.familyconnect.app.ui.moments.feed.components.MomentPhoto
import com.familyconnect.app.ui.moments.feed.components.relativeTime

@Composable
internal fun MomentDetailScreen(
    vm: MomentDetailViewModel,
    onBack: () -> Unit,
    onPlace: (MomentPlace) -> Unit,
    onEdit: (String) -> Unit,
) {
    val moment by vm.moment.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    val context = LocalContext.current
    var closed by remember { mutableStateOf(false) }
    var confirmDeleteMoment by rememberSaveable { mutableStateOf(false) }
    var commentToDelete by remember { mutableStateOf<MomentComment?>(null) }
    val inputFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is MomentDetailEvent.Show -> toast.show(context, event.message)
                is MomentDetailEvent.Close -> if (!closed) {
                    closed = true
                    event.message?.let { toast.show(context, it) }
                    onBack()
                }
            }
        }
    }

    val current = moment
    Column(Modifier.fillMaxSize().appBackground().safeDrawingPadding().imePadding()) {
        AppHeader(current?.let { stringResource(R.string.moments_someones_post, it.authorName) } ?: "", onBack)
        if (current == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val load = state.load
                if (load is CommentsLoad.Failed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(load.message.resolve())
                        TextButton(onClick = vm::retryComments) { Text(stringResource(R.string.moments_retry)) }
                    }
                } else CircularProgressIndicator()
            }
            return@Column
        }
        val isMine = current.isOwnedBy(state.myProfileId)
        val pendingSend = state.comments.lastOrNull()?.pending == true
        LaunchedEffect(state.comments.size, pendingSend) {
            if (pendingSend) listState.animateScrollToItem(listState.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1)
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(bottom = AppSpacing.regular)) {
            item {
                MomentHeader(
                    current,
                    owner = if (isMine) MomentOwnerActions(onEdit = { onEdit(current.id) }, onDelete = { confirmDeleteMoment = true }) else null,
                )
            }
            item { MomentPhoto(current, onPlace) }
            item { MomentActions(current, onReaction = vm::toggleReaction, onComments = { inputFocus.requestFocus() }) }
            item { Box(Modifier.padding(horizontal = AppSpacing.regular)) { MomentCaption(current) } }
            item {
                HorizontalDivider(Modifier.padding(top = AppSpacing.regular))
                Text(
                    if (current.commentCount > 0) {
                        pluralStringResource(R.plurals.moments_comments_count, current.commentCount, current.commentCount)
                    } else stringResource(R.string.moments_comments),
                    Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            when (val load = state.load) {
                CommentsLoad.Loading -> if (state.comments.isEmpty()) item {
                    Box(Modifier.fillMaxWidth().padding(AppSpacing.regular), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
                is CommentsLoad.Failed -> item {
                    Row(Modifier.fillMaxWidth().padding(start = AppSpacing.regular, end = AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        Text(load.message.resolve(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = vm::retryComments) { Text(stringResource(R.string.moments_retry)) }
                    }
                }
                CommentsLoad.Loaded -> if (state.comments.isEmpty()) item {
                    Text(
                        stringResource(R.string.moments_no_comments),
                        Modifier.padding(horizontal = AppSpacing.regular),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.comments, key = { it.id }) { comment ->
                CommentRow(
                    comment,
                    isMine = vm.isMine(comment),
                    isEditing = state.editing?.id == comment.id,
                    onEdit = { vm.startEditing(comment); inputFocus.requestFocus() },
                    onDelete = { commentToDelete = comment },
                )
            }
            if (state.canLoadMore) item(key = "more-comments") {
                Box(Modifier.fillMaxWidth().padding(top = AppSpacing.tiny), contentAlignment = Alignment.Center) {
                    if (state.loadingMore) {
                        CircularProgressIndicator(Modifier.padding(AppSpacing.small).size(20.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = vm::loadMoreComments) { Text(stringResource(R.string.moments_more_comments)) }
                    }
                }
            }
        }

        HorizontalDivider()
        state.editing?.let { EditingBar(onCancel = vm::cancelEditing) }
        CommentInput(
            draft = draft,
            onDraftChange = vm::updateDraft,
            editing = state.editing != null,
            sending = state.sending,
            onSubmit = vm::submit,
            modifier = Modifier.focusRequester(inputFocus),
        )
    }

    if (confirmDeleteMoment) {
        AppDialog(
            title = stringResource(R.string.moments_delete_title),
            text = stringResource(R.string.moments_delete_body),
            confirmText = stringResource(R.string.moments_delete),
            onConfirm = { confirmDeleteMoment = false; vm.deleteMoment() },
            onDismissRequest = { confirmDeleteMoment = false },
            dismissText = stringResource(R.string.moments_cancel),
            onDismiss = { confirmDeleteMoment = false },
            confirmStyle = AppDialogConfirmStyle.Destructive,
            confirmEnabled = !state.deletingMoment,
        )
    }
    commentToDelete?.let { comment ->
        AppDialog(
            title = stringResource(R.string.moments_delete_comment_title),
            text = stringResource(R.string.moments_delete_comment_body),
            confirmText = stringResource(R.string.moments_delete),
            onConfirm = { commentToDelete = null; vm.deleteComment(comment) },
            onDismissRequest = { commentToDelete = null },
            dismissText = stringResource(R.string.moments_cancel),
            onDismiss = { commentToDelete = null },
            confirmStyle = AppDialogConfirmStyle.Destructive,
        )
    }
}

@Composable
private fun EditingBar(onCancel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(start = AppSpacing.regular, end = AppSpacing.tiny),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Pencil, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.moments_editing_comment),
                Modifier.weight(1f).padding(start = AppSpacing.small),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppIconButton(onClick = onCancel, size = AppButtonSize.Small) {
                Icon(Lucide.X, stringResource(R.string.moments_cancel_editing), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CommentInput(
    draft: String,
    onDraftChange: (String) -> Unit,
    editing: Boolean,
    sending: Boolean,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTextField(
                draft,
                onDraftChange,
                stringResource(if (editing) R.string.moments_edit_comment_hint else R.string.moments_write_comment_hint),
                Modifier.weight(1f).then(modifier),
                singleLine = false,
                maxLines = 4,
            )
            val haptic = rememberTapHaptic()
            AppIconButton(
                onClick = { haptic(); onSubmit() },
                enabled = draft.isNotBlank() && !sending,
            ) {
                if (editing) Icon(Lucide.Check, stringResource(R.string.moments_save_comment)) else Icon(Lucide.Send, stringResource(R.string.moments_send_comment))
            }
        }
        if (draft.length >= COMMENT_COUNTER_FROM) {
            Text(
                "${draft.length}/$COMMENT_MAX_LENGTH",
                Modifier.align(Alignment.End).padding(end = 52.dp, top = AppSpacing.tiny),
                style = MaterialTheme.typography.labelSmall,
                color = if (draft.length >= COMMENT_MAX_LENGTH) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentRow(
    comment: MomentComment,
    isMine: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val authorName = if (comment.id.startsWith("local-")) stringResource(R.string.moments_you) else comment.authorName
    val commentOptionsLabel = stringResource(R.string.moments_comment_options)
    val editCommentAction = stringResource(R.string.moments_edit_comment_action)
    val deleteCommentAction = stringResource(R.string.moments_delete_comment_action)
    var menuOpen by remember { mutableStateOf(false) }
    val canChange = isMine && !comment.pending
    Row(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = 6.dp).alpha(if (comment.pending) .6f else 1f)) {
        AppAvatar(authorName, Modifier.size(36.dp).clip(CircleShape), comment.authorId)
        Column(Modifier.padding(start = AppSpacing.small).weight(1f)) {
            Box {
                Surface(
                    shape = BUBBLE_SHAPE,
                    color = if (isEditing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(BUBBLE_SHAPE)
                        .then(
                            if (canChange) {
                                Modifier
                                    .combinedClickable(onClickLabel = null, onLongClickLabel = commentOptionsLabel, onClick = {}, onLongClick = { menuOpen = true })
                                    .semantics {
                                        customActions = listOf(
                                            CustomAccessibilityAction(editCommentAction) { onEdit(); true },
                                            CustomAccessibilityAction(deleteCommentAction) { onDelete(); true },
                                        )
                                    }
                            } else Modifier,
                        ),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(authorName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                MomentMenu(menuOpen, onDismiss = { menuOpen = false }) {
                    MomentMenuItem(stringResource(R.string.moments_edit), Lucide.Pencil) { menuOpen = false; onEdit() }
                    MomentMenuItem(stringResource(R.string.moments_delete), Lucide.Trash2, destructive = true) { menuOpen = false; onDelete() }
                }
            }
            Text(
                when {
                    comment.pending -> stringResource(if (comment.id.startsWith("local-")) R.string.moments_sending_comment else R.string.moments_saving_comment)
                    comment.isEdited -> stringResource(R.string.moments_comment_edited, relativeTime(context, comment.createdAt))
                    else -> relativeTime(context, comment.createdAt)
                },
                Modifier.padding(start = 12.dp, top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val BUBBLE_SHAPE = RoundedCornerShape(18.dp)
private const val COMMENT_COUNTER_FROM = 1800
