package com.familyconnect.app.ui.family.creategroup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonStyle

@Composable
internal fun CreateGroupScreen(
    vm: CreateGroupViewModel,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val name by vm.name.collectAsStateWithLifecycle()
    val created = state as? CreateFamilyState.Created
    LaunchedEffect(created) { created?.let { onCreated(it.familyId) } }
    LaunchedEffect(state) {
        if ((state as? CreateFamilyState.Rejected)?.returnToFamily == true) onBack()
    }

    val pending = state == CreateFamilyState.Uncertain
    val submitting = state == CreateFamilyState.Submitting
    AppScreenLayout("Create Family", onBack) {
        item {
            AppTextField(
                value = name,
                onValueChange = vm::updateName,
                placeholder = "Family name",
                modifier = Modifier.fillMaxWidth(),
                error = (state as? CreateFamilyState.Rejected)?.message,
                enabled = !pending && !submitting && created == null,
            )
        }
        if (pending) {
            item { Text("The Family may already exist. Retry this request or go back to check your Families before starting again.") }
        }
        item {
            AppButton(
                text = if (pending) "Retry" else "Create Family",
                onClick = vm::submit,
                modifier = Modifier.fillMaxWidth(),
                enabled = name.isNotBlank() && created == null && !submitting,
                isLoading = submitting,
            )
        }
        if (pending) {
            item { AppButton("Start again", vm::startAgain, style = AppButtonStyle.TextOnly) }
        }
    }
}
