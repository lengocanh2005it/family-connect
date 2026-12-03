package com.familyconnect.app.ui.moments.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.components.MomentCard
import com.familyconnect.app.ui.moments.feed.components.MomentOwnerActions
import com.familyconnect.app.ui.moments.show

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedScreen(
    vm: FeedViewModel,
    onBack: () -> Unit,
    onCamera: () -> Unit,
    onOpenMoment: (String) -> Unit,
    onEditMoment: (String) -> Unit,
    onPlace: (MomentPlace) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val moments = state.moments
    val toast = LocalAppToastState.current
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(vm) { vm.messages.collect { toast.show(it) } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        AppHeader("Feed", onBack, actions = {
            AppIconButton(onClick = onCamera) { Icon(Lucide.Camera, "Create post") }
        })
        PullToRefreshBox(
            isRefreshing = state.loading && moments.isNotEmpty(),
            onRefresh = vm::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("page-list"),
                contentPadding = PaddingValues(bottom = AppSpacing.large),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                if (moments.isEmpty()) item {
                    when {
                        state.loading -> Box(Modifier.fillMaxWidth().padding(AppSpacing.large), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        state.error != null -> FeedNotice("Couldn’t load moments", state.error!!, action = "Try again", onAction = vm::refresh)
                        state.noFamily -> FeedNotice("No family yet", "Create or join a family to share moments.")
                        else -> FeedNotice("Start your group’s story", "No moments yet. Tap the camera to post the first one.")
                    }
                } else state.error?.let { error ->
                    item { Text(error, Modifier.padding(AppSpacing.regular), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
                items(moments, key = { it.id }) { moment ->
                    MomentCard(
                        moment = moment,
                        onLike = { vm.toggleLike(moment.id) },
                        onComments = { onOpenMoment(moment.id) },
                        onPlace = onPlace,
                        owner = if (moment.isOwnedBy(state.myProfileId)) {
                            MomentOwnerActions(onEdit = { onEditMoment(moment.id) }, onDelete = { confirmDeleteId = moment.id })
                        } else null,
                    )
                }
                if (state.canLoadMore && moments.isNotEmpty()) item(key = "load-more") {
                    LaunchedEffect(moments.size) { vm.loadMore() }
                    Box(Modifier.fillMaxWidth().padding(AppSpacing.regular), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        if (state.loadingMore) CircularProgressIndicator() else TextButton(onClick = vm::loadMore) { Text("Load more") }
                    }
                }
            }
        }
    }

    confirmDeleteId?.let { id ->
        AppDialog(
            title = "Delete this moment?",
            text = "It will be removed from the family feed. This can't be undone.",
            confirmText = "Delete",
            onConfirm = { confirmDeleteId = null; vm.deleteMoment(id) },
            onDismissRequest = { confirmDeleteId = null },
            dismissText = "Cancel",
            onDismiss = { confirmDeleteId = null },
            confirmStyle = AppDialogConfirmStyle.Destructive,
            confirmEnabled = state.deletingId == null,
        )
    }
}

@Composable
private fun FeedNotice(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(Modifier.fillMaxWidth().padding(AppSpacing.regular), shape = AppShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(AppSpacing.large), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body)
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}
