package com.familyconnect.app.ui.template

import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.repository.templaterepository.TemplateRepository
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.rememberAppToastState
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType

@Composable
internal fun TemplateScreen(vm: TemplateViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = rememberAppToastState()
    val content = when (val current = state) {
        is TemplateUiState.Loading -> current.previous
        is TemplateUiState.Error -> current.previous
        else -> current
    }
    LaunchedEffect(state) {
        toast.dismiss()
        val error = state as? TemplateUiState.Error ?: return@LaunchedEffect
        toast.show(
            message = error.message,
            type = AppToastType.Error,
            duration = AppToastDuration.Indefinite,
            action = AppToastAction("Retry", vm::retry),
        )
    }

    AppToastContainer(state = toast) {
        AppScreenLayout("State demo", onBack) {
            item { AppButton("Load content", { vm.load(TemplateRepository.Scenario.Content) }) }
            item { AppButton("Load empty", { vm.load(TemplateRepository.Scenario.Empty) }) }
            item { AppButton("Load transient error", { vm.load(TemplateRepository.Scenario.TransientError) }) }
            when (content) {
                is TemplateUiState.Content -> items(content.items) { Text(it) }
                TemplateUiState.Empty -> item { Text("No sample data yet.") }
                else -> item { Text("Choose a result to load sample data.") }
            }
        }
        AppLoadingOverlay(isLoading = state is TemplateUiState.Loading)
    }
}
