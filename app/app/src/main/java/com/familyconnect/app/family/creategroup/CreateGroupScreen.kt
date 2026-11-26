package com.familyconnect.app.family.creategroup

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppActionCard
import com.familyconnect.app.common.components.AppAvatar
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.components.AppTextField
import com.familyconnect.app.common.theme.AppSpacing

@Composable
internal fun CreateGroupScreen(vm: CreateGroupViewModel, onBack: () -> Unit) {
    val name by vm.name.collectAsStateWithLifecycle()
    val description by vm.description.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    AppScreenLayout("Tạo nhóm", onBack) {
        item {
            Text("Một nhóm mới,\nthêm nhiều kết nối.", style = MaterialTheme.typography.headlineSmall)
            Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit. Sed do eiusmod tempor incididunt.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { AppTextField(name, vm::updateName, "Tên nhóm *", Modifier.fillMaxWidth()) }
        item { AppTextField(description, vm::updateDescription, "Mô tả nhóm", Modifier.fillMaxWidth(), singleLine = false, minLines = 2, maxLines = 4) }
        item {
            Text("Mời người đã liên lạc", style = MaterialTheme.typography.titleMedium)
            Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.", style = MaterialTheme.typography.bodySmall)
        }
        items(vm.contacts, key = { it.id }) { contact ->
            AppActionCard(onClick = {
                vm.toggleMember(contact.id)
            }) {
                Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
                    AppAvatar(contact.name)
                    Text(contact.name, Modifier.weight(1f).padding(start = 12.dp))
                    Checkbox(checked = contact.id in selected, onCheckedChange = null)
                }
            }
        }
        item {
            Text("Tạo nhóm hiện chưa khả dụng.", style = MaterialTheme.typography.bodySmall)
            AppButton(
                text = "Tạo nhóm · ${selected.size + 1} thành viên",
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
