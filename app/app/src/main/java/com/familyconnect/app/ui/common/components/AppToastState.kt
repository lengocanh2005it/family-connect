package com.familyconnect.app.ui.common.components

import androidx.annotation.MainThread
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastData
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType

@Stable
class AppToastState {
    var currentToast by mutableStateOf<AppToastData?>(null)
        private set

    @MainThread
    fun show(
        message: String,
        type: AppToastType = AppToastType.Info,
        title: String? = null,
        duration: AppToastDuration = if (type == AppToastType.Loading) {
            AppToastDuration.Indefinite
        } else AppToastDuration.Short,
        action: AppToastAction? = null,
    ) {
        require(message.isNotBlank()) { "Toast message must not be blank" }
        currentToast = AppToastData(message, type, title?.takeIf { it.isNotBlank() }, duration, action)
    }

    @MainThread
    fun dismiss(toast: AppToastData? = currentToast) {
        if (currentToast === toast) currentToast = null
    }
}
