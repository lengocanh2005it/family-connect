package com.familyconnect.app.ui.family.members

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Card
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun FamilyMembersScreen(vm: FamilyMembersViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    AppScreenLayout("Family members", onBack) {
        when (val current = state) {
            FamilyMembersUiState.Loading -> item { CircularProgressIndicator() }
            is FamilyMembersUiState.Error -> item {
                Text(current.message, style = MaterialTheme.typography.bodyMedium)
                if (current.canRetry) {
                    AppButton("Try again", vm::retry, Modifier.padding(top = AppSpacing.medium), style = AppButtonStyle.Outlined)
                }
            }
            is FamilyMembersUiState.Content -> items(current.members, key = { it.userId }) { member ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
                        AppAvatar(member.displayName)
                        Text(member.displayName, Modifier.weight(1f).padding(start = 12.dp))
                        Text(
                            if (member.role == "OWNER") "Owner" else "Member",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
