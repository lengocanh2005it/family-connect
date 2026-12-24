package com.familyconnect.app.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.HandHelping
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.UserPlus
import com.composables.icons.lucide.WifiOff
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppEmptyState
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.formatting.formatAge
import com.familyconnect.app.ui.common.formatting.rememberTickingNow
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.home.share.SectionLabel
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@Composable
internal fun InboxScreen(vm: InboxViewModel, onBack: () -> Unit, onOpen: (InboxTarget) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = rememberAppToastState()
    val context = LocalContext.current
    val retryLabel = stringResource(R.string.chat_retry)
    val currentOnOpen by rememberUpdatedState(onOpen)
    // Back from a target (or the app coming forward) shows what changed meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(vm) { vm.openEvents.collect { currentOnOpen(it) } }
    LaunchedEffect(vm, retryLabel) {
        vm.notices.collect { notice ->
            toast.show(
                message = notice.text.resolve(context),
                type = if (notice.retry == null) AppToastType.Info else AppToastType.Error,
                action = notice.retry?.let { AppToastAction(retryLabel, it) },
            )
        }
    }
    val failed = state is InboxUiState.Error
    LaunchedEffect(failed, retryLabel) {
        val error = state as? InboxUiState.Error ?: return@LaunchedEffect toast.dismiss()
        toast.show(error.message.resolve(context), AppToastType.Error, duration = AppToastDuration.Indefinite, action = AppToastAction(retryLabel, vm::retry))
    }

    AppToastContainer(state = toast) {
        InboxContent(
            state = state,
            onBack = onBack,
            onOpen = vm::open,
            onMarkAllRead = vm::markAllRead,
            onLoadMore = vm::loadMore,
            onRetry = vm::retry,
        )
    }
}

@Composable
internal fun InboxContent(
    state: InboxUiState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    val now = rememberTickingNow()
    val locale = LocalConfiguration.current.locales[0]
    val content = state as? InboxUiState.Content
    AppScreenLayout(
        title = stringResource(R.string.inbox_title),
        onBack = onBack,
        actions = {
            if (content?.hasUnread == true) {
                AppButton(stringResource(R.string.inbox_mark_all_read), onMarkAllRead, style = AppButtonStyle.Text, size = AppButtonSize.Small, maxLines = 1)
            }
        },
        // Rows run edge to edge and bring their own padding.
        contentPadding = PaddingValues(bottom = AppSpacing.large),
        itemSpacing = 0.dp,
    ) {
        when (state) {
            InboxUiState.Empty -> item {
                Box(Modifier.fillParentMaxHeight(0.8f), contentAlignment = Alignment.Center) {
                    AppEmptyState(
                        Lucide.Bell,
                        stringResource(R.string.inbox_empty_title),
                        stringResource(R.string.inbox_empty_message),
                        framed = false,
                    )
                }
            }
            is InboxUiState.Error -> item {
                Box(Modifier.fillParentMaxHeight(0.8f), contentAlignment = Alignment.Center) {
                    AppEmptyState(
                        Lucide.WifiOff,
                        stringResource(R.string.inbox_load_error_title),
                        state.message.resolve(),
                        action = stringResource(R.string.inbox_try_again),
                        onAction = onRetry,
                        framed = false,
                    )
                }
            }
            is InboxUiState.Content -> {
                val startOfToday = now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()
                // Newest first, so each group stays one run of the list.
                val (today, earlier) = state.items.partition { it.latestAt >= startOfToday }
                inboxGroup("today", UiText(R.string.inbox_today), today, now, locale, onOpen)
                inboxGroup("earlier", UiText(R.string.inbox_earlier), earlier, now = null, locale, onOpen)
                if (state.canLoadMore) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = AppSpacing.small), contentAlignment = Alignment.Center) {
                            AppButton(stringResource(R.string.inbox_show_older), onLoadMore, style = AppButtonStyle.Text, isLoading = state.loadingMore)
                        }
                    }
                }
            }
            InboxUiState.Loading -> Unit
        }
    }
    AppLoadingOverlay(isLoading = state is InboxUiState.Loading)
}

/** Rows show their age when [now] is given, else their date. */
private fun LazyListScope.inboxGroup(key: String, label: UiText, rows: List<InboxItem>, now: Instant?, locale: Locale, onOpen: (String) -> Unit) {
    if (rows.isEmpty()) return
    item(key = "group-$key") { SectionLabel(label.resolve(), Modifier.padding(start = AppSpacing.medium, top = AppSpacing.regular, end = AppSpacing.medium)) }
    items(rows, key = { it.id }) { item ->
        InboxRow(item, time = now?.let { formatAge(item.latestAt, it).resolve() } ?: item.latestAt.toDisplayDateTime(locale = locale), onClick = { onOpen(item.id) }, modifier = Modifier.animateItem())
    }
}

@Composable
private fun InboxRow(item: InboxItem, time: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val title = item.title.resolve()
    val detail = item.detail?.resolve()
    val unreadLabel = stringResource(R.string.inbox_unread)
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = listOfNotNull(if (item.unread) unreadLabel else null, title, detail, time).joinToString(". ")
            }
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        // Decorative: the title already says it. Only a request for help gets the accent color.
        AppIconBadge(
            item.kind.icon,
            if (item.isHelp) Modifier.testTag("inbox_help_icon") else Modifier,
            size = 44.dp,
            highlighted = item.isHelp,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.unread) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                listOfNotNull(detail, time).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (item.unread) Box(Modifier.size(8.dp).background(colors.primary, CircleShape))
    }
}

private val NotificationType.icon: ImageVector
    get() = when (this) {
        NotificationType.MEMBER_JOINED -> Lucide.UserPlus
        NotificationType.COMMENT_ADDED -> Lucide.Image
        NotificationType.CHECKIN_CREATED -> Lucide.MapPin
        NotificationType.DM_RECEIVED -> Lucide.Mail
        NotificationType.GROUP_MESSAGES -> Lucide.MessageCircle
        NotificationType.HELP_REQUESTED -> Lucide.HandHelping
        NotificationType.Unknown -> Lucide.Bell
    }

@Composable
private fun InboxPreview(state: InboxUiState) {
    FamilyConnectTheme { InboxContent(state, {}, {}, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun InboxContentPreview() {
    val now = Instant.now()
    InboxPreview(
        InboxUiState.Content(
            listOf(
                InboxItem("1", UiText(R.string.inbox_asked_for_help, "Huy"), UiText(R.string.inbox_in_family_chat), now, true, NotificationType.HELP_REQUESTED),
                InboxItem("2", UiText.plural(R.plurals.inbox_new_family_messages, 4, 4), UiText(R.string.inbox_latest_from, "Huy"), now, true, NotificationType.GROUP_MESSAGES),
                InboxItem("3", UiText(R.string.inbox_joined_family, "Huy"), null, now.minusSeconds(200_000), false, NotificationType.MEMBER_JOINED),
            ),
            canLoadMore = true,
        ),
    )
}

@Preview(showBackground = true)
@Composable
private fun InboxEmptyPreview() = InboxPreview(InboxUiState.Empty)
