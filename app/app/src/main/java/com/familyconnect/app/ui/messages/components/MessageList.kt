package com.familyconnect.app.ui.messages.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppSearchField
import com.familyconnect.app.ui.common.components.AppSkeleton
import com.familyconnect.app.ui.common.components.loadingSemantics
import androidx.compose.foundation.background
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.model.Conversation

/**
 * The caller's conversations: their Family's group chat (direct messages join it with F17).
 * Without a Family ([noFamily]) there is nothing to chat in yet, so it offers create or join.
 */
@Composable
internal fun MessageList(
    conversations: List<Conversation>,
    noFamily: Boolean,
    loading: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onCreateOrJoin: () -> Unit,
    onChat: (Conversation) -> Unit,
) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
        Text(stringResource(R.string.messages_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.messages_subtitle), style = MaterialTheme.typography.bodyMedium)
        if (noFamily) {
            Column(
                Modifier.fillMaxWidth().testTag("no-family").padding(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
            ) {
                Text(stringResource(R.string.messages_no_family))
                AppButton(stringResource(R.string.messages_create_or_join), onClick = onCreateOrJoin, modifier = Modifier.fillMaxWidth())
            }
            return@Column
        }
        AppSearchField(
            query,
            onQueryChange,
            stringResource(R.string.messages_search),
            Modifier.fillMaxWidth().padding(top = 12.dp),
            leadingIcon = { Icon(Lucide.Search, null) },
        )
        // A fixed height: rows arrive while the sheet is still sliding in, and a sheet whose content
        // changes height during that animation can stay hidden (seen on about half the openings).
        LazyColumn(Modifier.fillMaxWidth().testTag("conversation-list").height(360.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            // After an error the list is just empty; the toast says why.
            if (conversations.isEmpty() && query.isNotBlank() && !loading) item {
                Text(stringResource(R.string.messages_no_results, query))
            }
            items(conversations, key = { it.key }) { conversation ->
                AppActionCard(onClick = { onChat(conversation) }) {
                    Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                        AppAvatar(conversation.name, Modifier.size(50.dp), conversation.peerUserId)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
                            Text(conversation.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(if (conversation.isGroup) R.string.messages_family_group_chat else R.string.messages_direct_message),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            val missing = LOADING_ROWS - conversations.size
            if (loading && missing > 0) item(key = "loading") {
                Column(Modifier.loadingSemantics(), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    repeat(missing) { ConversationSkeleton() }
                }
            }
        }
    }
}

private const val LOADING_ROWS = 3

@Composable
private fun ConversationSkeleton() {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, AppShapes.card).padding(AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppSkeleton(Modifier.size(50.dp))
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            AppSkeleton(Modifier.size(150.dp, 14.dp))
            AppSkeleton(Modifier.size(90.dp, 12.dp))
        }
    }
}
