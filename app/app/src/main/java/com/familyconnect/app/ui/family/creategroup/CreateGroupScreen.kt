package com.familyconnect.app.ui.family.creategroup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField

@Composable
internal fun CreateGroupScreen(vm: CreateGroupViewModel, onBack: () -> Unit, onCreated: (familyId: String) -> Unit) {
    val name by vm.name.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val submitting = state is CreateFamilyUiState.Submitting
    LaunchedEffect(state) {
        (state as? CreateFamilyUiState.Created)?.let { onCreated(it.familyId) }
    }
    AppScreenLayout("Create family", onBack) {
        item {
            Text("A private space\nfor your family.", style = MaterialTheme.typography.headlineSmall)
            Text(
                "You become the owner. Invite members with a QR code after the family is created.",
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppTextField(
                name,
                vm::updateName,
                "Family name *",
                Modifier.fillMaxWidth(),
                error = (state as? CreateFamilyUiState.Failed)?.message,
                enabled = !submitting,
            )
        }
        item {
            AppButton(
                text = "Create family",
                onClick = vm::create,
                enabled = name.isNotBlank() && !submitting,
                isLoading = submitting,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
