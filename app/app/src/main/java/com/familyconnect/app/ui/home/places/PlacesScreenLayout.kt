package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.familyconnect.app.ui.common.components.*
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType

@Composable
internal fun PlacesScreenLayout(
    title: String,
    onBack: () -> Unit,
    busy: Boolean,
    error: String?,
    onRetry: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val toast = rememberAppToastState()
    LaunchedEffect(error) {
        toast.dismiss()
        if (error != null) toast.show(
            message = error,
            type = AppToastType.Error,
            duration = AppToastDuration.Indefinite,
            action = AppToastAction("Retry", onRetry),
        )
    }
    AppToastContainer(state = toast) {
        AppScreenLayout(title, onBack, content = content)
        AppLoadingOverlay(busy)
    }
}
