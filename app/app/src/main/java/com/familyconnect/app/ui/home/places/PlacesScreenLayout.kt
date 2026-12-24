package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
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
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val toast = rememberAppToastState()
    val retry = stringResource(R.string.places_retry)
    LaunchedEffect(error) {
        toast.dismiss()
        if (error != null) toast.show(
            message = error,
            type = AppToastType.Error,
            duration = AppToastDuration.Indefinite,
            action = AppToastAction(retry, onRetry),
        )
    }
    AppToastContainer(state = toast) {
        AppScreenLayout(title, onBack, actions = actions, content = content)
        AppLoadingOverlay(busy)
    }
}
