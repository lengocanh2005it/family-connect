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
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppSearchField
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.model.Conversation

@Composable
internal fun MessageList(
    conversations: List<Conversation>,
    groups: Boolean,
    query: String,
    onGroupsChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onAdd: () -> Unit,
    onChat: (Conversation) -> Unit,
) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
        Text("Messages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            AppChoiceChip(text = "Groups", selected = groups, onClick = { onGroupsChange(true) })
            AppChoiceChip(text = "Direct", selected = !groups, onClick = { onGroupsChange(false) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppSearchField(query, onQueryChange, "Search conversations", Modifier.weight(1f), leadingIcon = { Icon(Lucide.Search, null) })
            AppIconButton(onClick = onAdd) { Icon(Lucide.Plus, "Add contact") }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag("conversation-list").heightIn(min = 220.dp, max = 420.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            if (conversations.isEmpty()) item { Text("No matching conversations yet.") }
            items(conversations, key = { it.id }) { conversation ->
                AppActionCard(onClick = { onChat(conversation) }) {
                    Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                        AppAvatar(conversation.name, Modifier.size(50.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
                            Text(conversation.name, fontWeight = FontWeight.SemiBold)
                            Text(conversation.detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (groups) Text("Lorem ipsum.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}
