package com.familyconnect.app.ui.messages.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.messages.DirectRow
import com.familyconnect.app.ui.messages.MemberRow
import com.familyconnect.app.ui.messages.MessagesUiState

@Composable
internal fun MessageList(
    state: MessagesUiState.Ready,
    onFamily: (String) -> Unit,
    onGroup: () -> Unit,
    onDirect: (DirectRow) -> Unit,
    onMember: (MemberRow) -> Unit,
) {
    if (state.families.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = AppSpacing.small), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            state.families.forEach { AppChoiceChip(it.name, it.id == state.family.id, { onFamily(it.id) }) }
        }
    }
    if (state.openFailed) Text("Could not open the chat. Try again.", color = MaterialTheme.colorScheme.error)
    LazyColumn(Modifier.fillMaxWidth().testTag("conversation-list").heightIn(min = 220.dp, max = 480.dp), contentPadding = PaddingValues(vertical = AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        item { ConversationRow(state.family.name, "Family group chat", Lucide.Users, onGroup) }
        item { Section("Direct messages") }
        if (state.directs.isEmpty()) item { Text("No direct messages yet.", style = MaterialTheme.typography.bodySmall) }
        items(state.directs, key = { it.conversationId }) { ConversationRow(it.name, "Direct message", Lucide.MessageCircle) { onDirect(it) } }
        if (state.members.isNotEmpty()) item { Section("Start a chat") }
        items(state.members, key = { it.userId }) {
            ConversationRow(it.name, if (state.opening) "Opening…" else "Send a direct message", Lucide.Plus) { onMember(it) }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(top = AppSpacing.small), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ConversationRow(name: String, detail: String, icon: ImageVector, onClick: () -> Unit) {
    AppActionCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            AppAvatar(name, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}
