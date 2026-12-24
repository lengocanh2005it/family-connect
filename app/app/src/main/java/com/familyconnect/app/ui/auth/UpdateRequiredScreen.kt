package com.familyconnect.app.ui.auth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
import kotlinx.coroutines.launch

/**
 * Blocking gate shown when the server answers `426 APP_UPDATE_REQUIRED` to this build.
 * Secondary actions are only present when the caller supplies them: signed-in gates wire
 * "Stop sharing" and "Log out" to the server-exempt endpoints so a forced update can never
 * trap a user into continuing to share location.
 */
@Composable
internal fun UpdateRequiredScreen(
    currentVersion: String,
    onUpdate: () -> Unit,
    onViewCached: (() -> Unit)? = null,
    onStopSharing: (suspend () -> ApiResult<Unit>)? = null,
    onLogout: (() -> Unit)? = null,
) {
    var stopMessage by remember { mutableStateOf<UiText?>(null) }
    var stopping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize()
            .appBackground()
            .safeDrawingPadding()
            .padding(AppSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconBadge(Lucide.Download, size = 72.dp, highlighted = true)
        Text(
            stringResource(R.string.auth_update_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.auth_update_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.auth_update_version, currentVersion),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        AppButton(text = stringResource(R.string.auth_update_app), onClick = onUpdate, modifier = Modifier.fillMaxWidth(), size = AppButtonSize.Large)
        if (onViewCached != null) {
            AppButton(
                text = stringResource(R.string.auth_view_cached),
                onClick = onViewCached,
                style = AppButtonStyle.TextOnly,
            )
        }
        stopMessage?.let { Text(it.resolve(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
        if (onStopSharing != null) {
            AppButton(
                text = stringResource(R.string.auth_stop_sharing),
                onClick = {
                    stopping = true
                    scope.launch {
                        stopMessage = when (onStopSharing()) {
                            is ApiResult.Success -> UiText(R.string.auth_sharing_stopped)
                            is ApiResult.Failure -> UiText(R.string.auth_stop_sharing_failed)
                        }
                        stopping = false
                    }
                },
                style = AppButtonStyle.TextOnly,
                enabled = !stopping,
                isLoading = stopping,
            )
        }
        if (onLogout != null) {
            AppButton(
                text = stringResource(R.string.auth_log_out),
                onClick = onLogout,
                style = AppButtonStyle.TextOnly,
            )
        }
    }
}

/** Play Store first, web listing as fallback; no-ops when no handler exists (sideloaded builds). */
internal fun openAppUpdate(context: Context) {
    val marketIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("market://details?id=${BuildConfig.APPLICATION_ID}"),
    )
    try {
        context.startActivity(marketIntent)
    } catch (_: ActivityNotFoundException) {
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"),
        )
        try {
            context.startActivity(webIntent)
        } catch (_: ActivityNotFoundException) {
            // Nothing can handle the store link on this device; the screen text above remains.
        }
    }
}
