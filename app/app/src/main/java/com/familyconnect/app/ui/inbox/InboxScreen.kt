package com.familyconnect.app.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.InboxEventType
import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.model.InboxTarget
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.realtime.FollowRealtimeEffect
import com.familyconnect.app.ui.common.theme.AppSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxScreen(vm: InboxViewModel, onBack: () -> Unit, onOpen: (InboxTarget) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = rememberAppToastState()
    FollowRealtimeEffect(vm) { vm.followRealtime() }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is InboxEvent.Open -> onOpen(event.target)
                is InboxEvent.Message -> toast.show(event.text)
            }
        }
    }

    AppToastContainer(state = toast) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            AppHeader("Inbox", onBack, actions = {
                if ((state as? InboxUiState.Content)?.hasUnread == true) {
                    AppButton("Mark all read", vm::markAllRead, style = AppButtonStyle.TextOnly)
                }
            })
            when (val current = state) {
                InboxUiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                is InboxUiState.Error -> Message(current.message) { AppButton("Retry", vm::load) }
                is InboxUiState.Empty -> PullToRefreshBox(current.isRefreshing, vm::refresh, Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize()) { item { Message("No notifications yet.") } }
                }
                is InboxUiState.Content -> PullToRefreshBox(current.isRefreshing, vm::refresh, Modifier.fillMaxSize()) {
                    InboxList(current, onOpen = vm::open, onLoadMore = vm::loadMore)
                }
            }
        }
    }
}

@Composable
private fun InboxList(state: InboxUiState.Content, onOpen: (InboxItem) -> Unit, onLoadMore: () -> Unit) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 3 } == true }
    }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd && !state.loadMoreFailed) onLoadMore() }
    LazyColumn(Modifier.fillMaxSize(), listState) {
        items(state.items, key = { it.id }) { InboxRow(it) { onOpen(it) } }
        when {
            state.isLoadingMore -> item { Box(Modifier.fillMaxWidth().padding(AppSpacing.regular), Alignment.Center) { CircularProgressIndicator() } }
            state.loadMoreFailed -> item { Message("Couldn't load older notifications.") { AppButton("Retry", onLoadMore) } }
        }
    }
}

@Composable
private fun InboxRow(item: InboxItem, onClick: () -> Unit) {
    val title = inboxTitle(item)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (item.isRead) title else "Unread. $title" }
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        Icon(item.type.icon(), contentDescription = null, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.SemiBold)
            Text(item.latestAt.toDisplayDateTime(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!item.isRead) Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

@Composable
private fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(AppSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

private fun InboxEventType.icon(): ImageVector = when (this) {
    InboxEventType.MemberJoined -> Lucide.UserPlus
    InboxEventType.CommentAdded -> Lucide.MessageSquare
    InboxEventType.CheckInCreated -> Lucide.MapPin
    InboxEventType.DirectMessage -> Lucide.Mail
    InboxEventType.GroupMessages -> Lucide.MessagesSquare
    InboxEventType.Unknown -> Lucide.Bell
}

internal fun inboxTitle(item: InboxItem): String {
    val actor = item.actorName ?: "A family member"
    return when (item.type) {
        InboxEventType.MemberJoined -> "$actor joined the family"
        InboxEventType.CommentAdded -> "$actor commented on your moment"
        InboxEventType.CheckInCreated -> "$actor checked in"
        InboxEventType.DirectMessage -> "$actor sent you a message"
        InboxEventType.GroupMessages ->
            if (item.count == 1) "1 new message in the family chat" else "${item.count} new messages in the family chat"
        InboxEventType.Unknown -> "New activity"
    }
}
