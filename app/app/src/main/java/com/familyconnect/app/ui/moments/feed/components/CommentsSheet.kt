package com.familyconnect.app.ui.moments.feed.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.model.Moment

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentsSheet(moment: Moment, onDismiss: () -> Unit, onSend: (String, String?) -> Unit) {
    var draft by rememberSaveable(moment.id) { mutableStateOf("") }
    var replyTo by rememberSaveable(moment.id) { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(AppSpacing.regular)) {
            Text("Comments on this moment", style = MaterialTheme.typography.titleLarge)
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                if (moment.comments.isEmpty()) item { Text("Lorem ipsum dolor sit amet.") }
                moment.comments.filter { it.parentId == null }.forEach { root ->
                    item(key = root.id) {
                        Column {
                            Text(root.text)
                            AppButton(text = "Reply", onClick = { replyTo = root.id }, style = AppButtonStyle.Text)
                        }
                    }
                    items(moment.comments.filter { it.parentId == root.id }, key = { it.id }) { reply ->
                        Text(reply.text, Modifier.padding(start = 28.dp).background(MaterialTheme.colorScheme.surfaceVariant, AppShapes.small).padding(AppSpacing.medium))
                    }
                }
            }
            if (replyTo != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reply: ${moment.comments.firstOrNull { it.id == replyTo }?.text.orEmpty()}", Modifier.weight(1f), maxLines = 2)
                AppButton(text = "Cancel", onClick = { replyTo = null }, style = AppButtonStyle.Text)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(draft, { draft = it }, "Write a comment…", Modifier.weight(1f), singleLine = false, maxLines = 3)
                AppIconButton(onClick = { onSend(draft, replyTo); draft = ""; replyTo = null }, enabled = draft.isNotBlank()) { Icon(Lucide.Send, "Send comment") }
            }
        }
    }
}
