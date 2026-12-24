package com.familyconnect.app.ui.moments.feed

import androidx.compose.foundation.layout.Box
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.ui.common.components.AppEmptyState
import com.familyconnect.app.ui.common.components.OfflineBanner
import com.familyconnect.app.ui.common.components.SyncStatusChip
import com.familyconnect.app.ui.common.components.syncStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.Moment
import com.familyconnect.app.core.outbox.OutboxMoment
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.components.loadingSemantics
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle
import com.familyconnect.app.ui.common.model.outboxFailureText
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
import com.familyconnect.app.ui.moments.feed.components.MomentCard
import com.familyconnect.app.ui.moments.feed.components.MomentCardSkeleton
import com.familyconnect.app.ui.moments.feed.components.MomentOwnerActions
import com.familyconnect.app.ui.moments.show
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.resolve

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedScreen(
    vm: FeedViewModel,
    onBack: () -> Unit,
    onCamera: () -> Unit,
    onOpenMoment: (Moment) -> Unit,
    onEditMoment: (Moment) -> Unit,
    onPlace: (MomentPlace) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pendingPosts by vm.pendingPosts.collectAsStateWithLifecycle()
    val pendingActionId by vm.pendingActionId.collectAsStateWithLifecycle()
    val content = state as? FeedUiState.Content
    val toast = LocalAppToastState.current
    val context = LocalContext.current
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscardId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(vm, context) { vm.messages.collect { toast.show(context, it) } }

    Column(Modifier.fillMaxSize().appBackground().safeDrawingPadding()) {
        AppHeader(stringResource(R.string.moments_feed), onBack, actions = {
            AppIconButton(onClick = onCamera) { Icon(Lucide.Camera, stringResource(R.string.moments_create_post)) }
        })
        OfflineBanner(Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small))
        PullToRefreshBox(
            isRefreshing = content?.refreshing == true,
            onRefresh = vm::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("page-list"),
                contentPadding = PaddingValues(bottom = AppSpacing.large),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                if (pendingPosts.isNotEmpty()) item(key = "pending-posts-title") {
                    Text(stringResource(R.string.moments_pending_posts), Modifier.padding(horizontal = AppSpacing.regular),
                        style = MaterialTheme.typography.titleMedium)
                }
                items(pendingPosts, key = { "pending-${it.requestId}" }) { post ->
                    PendingPostCard(post, actionsEnabled = pendingActionId == null,
                        onRetry = { vm.retryPendingPost(post.requestId) },
                        onDiscard = { confirmDiscardId = post.requestId })
                }
                when (val current = state) {
                    is FeedUiState.Loading -> item(key = "loading") {
                        Column(Modifier.loadingSemantics(), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                            repeat(2) { MomentCardSkeleton() }
                        }
                    }
                    is FeedUiState.Empty -> item {
                        if (current.noFamily) {
                            FeedNotice(stringResource(R.string.moments_no_family), stringResource(R.string.moments_join_family))
                        } else {
                            FeedNotice(stringResource(R.string.moments_start_story), stringResource(R.string.moments_first_post))
                        }
                    }
                    is FeedUiState.Error -> item {
                        FeedNotice(stringResource(R.string.moments_load_error), current.message.resolve(), action = stringResource(R.string.moments_try_again), onAction = vm::retry)
                    }
                    is FeedUiState.Content -> {
                        items(current.moments, key = { it.id }) { moment ->
                            MomentCard(
                                moment = moment,
                                onOpen = { onOpenMoment(moment) },
                                onReaction = { vm.toggleReaction(moment.id, it) },
                                onComments = { onOpenMoment(moment) },
                                onPlace = onPlace,
                                owner = if (moment.isOwnedBy(current.myProfileId)) {
                                    MomentOwnerActions(
                                        onEdit = { onEditMoment(moment) },
                                        onDelete = { confirmDeleteId = moment.id },
                                    )
                                } else null,
                            )
                        }
                        if (current.canLoadMore || current.error != null) item(key = "load-more") {
                            val error = current.error
                            val canAutoLoad = current.canLoadMore && !current.refreshing && !current.loadingMore && error == null
                            LaunchedEffect(current.moments.size, canAutoLoad) {
                                if (canAutoLoad) vm.loadMore()
                            }
                            if (error != null) {
                                FeedNotice(stringResource(R.string.moments_load_error), error.resolve(), action = stringResource(R.string.moments_try_again), onAction = vm::retry)
                            } else if (current.loadingMore) {
                                Box(Modifier.fillMaxWidth().padding(AppSpacing.regular), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDiscardId?.let { id ->
        AppDialog(
            title = stringResource(R.string.moments_discard_saved_title),
            text = stringResource(R.string.moments_discard_saved_body),
            confirmText = stringResource(R.string.moments_remove),
            onConfirm = { confirmDiscardId = null; vm.discardPendingPost(id) },
            onDismissRequest = { confirmDiscardId = null },
            dismissText = stringResource(R.string.moments_cancel),
            onDismiss = { confirmDiscardId = null },
            confirmStyle = AppDialogConfirmStyle.Destructive,
            confirmEnabled = pendingActionId == null,
        )
    }

    confirmDeleteId?.let { id ->
        AppDialog(
            title = stringResource(R.string.moments_delete_title),
            text = stringResource(R.string.moments_delete_body),
            confirmText = stringResource(R.string.moments_delete),
            onConfirm = { confirmDeleteId = null; vm.deleteMoment(id) },
            onDismissRequest = { confirmDeleteId = null },
            dismissText = stringResource(R.string.moments_cancel),
            onDismiss = { confirmDeleteId = null },
            confirmStyle = AppDialogConfirmStyle.Destructive,
            confirmEnabled = state.deletingId == null,
        )
    }
}

@Composable
private fun PendingPostCard(post: OutboxMoment, actionsEnabled: Boolean, onRetry: () -> Unit, onDiscard: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular), shape = AppShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(post.caption?.takeIf { it.isNotBlank() } ?: stringResource(R.string.moments_photo_post), style = MaterialTheme.typography.titleSmall)
            post.state.syncStatus()?.let { status ->
                SyncStatusChip(
                    status = status,
                    detail = post.failureReason?.let(::outboxFailureText)?.resolve() ?: stringResource(R.string.moments_failed_send),
                    onRetry = onRetry.takeIf { post.canRetry },
                    retryEnabled = actionsEnabled,
                )
            }
            if (post.state == OutboxState.FAILED) {
                TextButton(onClick = onDiscard, enabled = actionsEnabled) { Text(stringResource(R.string.moments_remove)) }
            }
        }
    }
}

@Composable
private fun FeedNotice(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Box(Modifier.padding(AppSpacing.regular)) {
        AppEmptyState(Lucide.Camera, title, body, action = action, onAction = onAction)
    }
}
