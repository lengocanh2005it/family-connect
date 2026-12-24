package com.familyconnect.app.ui.family.creategroup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve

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
    AppScreenLayout(stringResource(R.string.create_family_title), onBack) {
        item {
            AppTextField(
                value = name,
                onValueChange = vm::updateName,
                placeholder = stringResource(R.string.create_family_name_example),
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.create_family_name_placeholder),
                error = (state as? CreateFamilyState.Rejected)?.message?.resolve(),
                enabled = !pending && !submitting && created == null,
            )
        }
        if (pending) {
            item { Text(stringResource(R.string.create_family_uncertain_message)) }
        }
        item {
            AppButton(
                text = stringResource(if (pending) R.string.create_family_retry else R.string.create_family_action),
                onClick = vm::submit,
                modifier = Modifier.fillMaxWidth(),
                size = AppButtonSize.Large,
                enabled = name.isNotBlank() && created == null && !submitting,
                isLoading = submitting,
            )
        }
        if (pending) {
            item { AppButton(stringResource(R.string.create_family_start_again), vm::startAgain, style = AppButtonStyle.TextOnly) }
        }
    }
}
