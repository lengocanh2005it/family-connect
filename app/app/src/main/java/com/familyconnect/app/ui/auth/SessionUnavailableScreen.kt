package com.familyconnect.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground

@Composable
internal fun SessionUnavailableScreen(
    onRetry: () -> Unit,
    message: String? = null,
) {
    val resolvedMessage = message ?: stringResource(R.string.auth_session_unavailable)
    Column(
        modifier = Modifier.fillMaxSize()
            .appBackground()
            .safeDrawingPadding()
            .padding(AppSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconBadge(Lucide.CloudOff, size = 72.dp)
        Text(
            resolvedMessage,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        AppButton(text = stringResource(R.string.auth_try_again), onClick = onRetry, modifier = Modifier.fillMaxWidth(), size = AppButtonSize.Large)
    }
}
