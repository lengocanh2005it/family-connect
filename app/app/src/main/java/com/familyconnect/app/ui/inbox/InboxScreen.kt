package com.familyconnect.app.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import com.composables.icons.lucide.HandHelping
import com.composables.icons.lucide.Lucide
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun InboxScreen(vm: InboxViewModel, onBack: () -> Unit, onOpen: (InboxTarget) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = rememberAppToastState()
    val currentOnOpen by rememberUpdatedState(onOpen)
    // Back from a target (or the app coming forward) shows what changed meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(vm) { vm.openEvents.collect { currentOnOpen(it) } }
    LaunchedEffect(vm) {
        vm.notices.collect { notice ->
            toast.show(
                message = notice.text,
                type = if (notice.retry == null) AppToastType.Info else AppToastType.Error,
                action = notice.retry?.let { AppToastAction("Retry", it) },
            )
        }
    }
    val failed = state is InboxUiState.Error
    LaunchedEffect(failed) {
        val error = state as? InboxUiState.Error ?: return@LaunchedEffect toast.dismiss()
        toast.show(error.message, AppToastType.Error, duration = AppToastDuration.Indefinite, action = AppToastAction("Retry", vm::retry))
    }

    AppToastContainer(state = toast) {
        val content = state as? InboxUiState.Content
        AppScreenLayout(
            title = "Inbox",
            onBack = onBack,
            actions = {
                if (content?.hasUnread == true) TextButton(onClick = vm::markAllRead) { Text("Mark all read") }
            },
        ) {
            when (val current = state) {
                InboxUiState.Empty -> item { Text("No notifications yet. New members, comments, check-ins and messages show up here.") }
                is InboxUiState.Error -> item { Text("Couldn't load your inbox.") }
                is InboxUiState.Content -> {
                    items(current.items, key = { it.id }) { item -> InboxRow(item, onClick = { vm.open(item.id) }) }
                    if (current.canLoadMore) {
                        item {
                            AppButton(
                                "Show older",
                                vm::loadMore,
                                Modifier.fillMaxWidth(),
                                style = AppButtonStyle.Secondary,
                                isLoading = current.loadingMore,
                            )
                        }
                    }
                }
                InboxUiState.Loading -> Unit
            }
        }
        AppLoadingOverlay(isLoading = state is InboxUiState.Loading)
    }
}

@Composable
private fun InboxRow(item: InboxItem, onClick: () -> Unit) {
    val time = item.latestAt.toDisplayDateTime()
    AppActionCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = listOfNotNull(if (item.unread) "Unread" else null, item.title, item.detail, time).joinToString(". ")
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(AppSpacing.regular), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp)) {
                if (item.unread) Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
            if (item.isHelp) {
                // Decorative: the title already says it. Not an emergency sign, just a marker for the row.
                Icon(
                    Lucide.HandHelping,
                    contentDescription = null,
                    modifier = Modifier.padding(start = AppSpacing.regular).size(24.dp).testTag("inbox_help_icon"),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f).padding(start = AppSpacing.regular)) {
                Text(item.title, fontWeight = if (item.unread) FontWeight.SemiBold else FontWeight.Normal)
                item.detail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
