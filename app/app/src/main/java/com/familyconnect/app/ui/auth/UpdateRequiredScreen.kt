package com.familyconnect.app.ui.auth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.text.style.TextAlign
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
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
    var stopMessage by remember { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(AppSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Update Family Connect",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            "This version of the app is no longer supported. Update to the latest version to keep " +
                "using Family Connect. Your saved data stays on this device.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            "You're using version $currentVersion",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        AppButton(text = "Update app", onClick = onUpdate)
        if (onViewCached != null) {
            AppButton(
                text = "View cached data",
                onClick = onViewCached,
                style = AppButtonStyle.TextOnly,
            )
        }
        if (stopMessage != null) {
            Text(
                stopMessage!!,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        if (onStopSharing != null) {
            AppButton(
                text = "Stop sharing",
                onClick = {
                    stopping = true
                    scope.launch {
                        stopMessage = when (onStopSharing()) {
                            is ApiResult.Success -> "Sharing stopped."
                            is ApiResult.Failure -> "Couldn't stop sharing. Try again."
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
                text = "Log out",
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
