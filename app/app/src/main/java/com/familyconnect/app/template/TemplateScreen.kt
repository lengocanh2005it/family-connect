package com.familyconnect.app.template

import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppLoadingOverlay
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.components.AppToastContainer
import com.familyconnect.app.common.components.rememberAppToastState
import com.familyconnect.app.model.AppToastAction
import com.familyconnect.app.model.AppToastDuration
import com.familyconnect.app.model.AppToastType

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

    // Keep the retry toast local so leaving this example cannot affect another screen.
    AppToastContainer(state = toast) {
        AppScreenLayout("Màn mẫu trạng thái", onBack) {
            item { AppButton("Tải Content", { vm.load(TemplateRepository.Scenario.Content) }) }
            item { AppButton("Tải Empty", { vm.load(TemplateRepository.Scenario.Empty) }) }
            item { AppButton("Tải lỗi tạm thời", { vm.load(TemplateRepository.Scenario.TransientError) }) }
            when (content) {
                is TemplateUiState.Content -> items(content.items) { Text(it) }
                TemplateUiState.Empty -> item { Text("Chưa có dữ liệu mẫu.") }
                else -> item { Text("Chọn một kết quả để tải dữ liệu mẫu.") }
            }
        }
        AppLoadingOverlay(isLoading = state is TemplateUiState.Loading)
    }
}
