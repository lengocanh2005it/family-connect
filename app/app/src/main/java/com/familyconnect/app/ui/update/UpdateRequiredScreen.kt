package com.familyconnect.app.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing

/** Wraps the whole app: shows the update screen on 426 and, after "View saved data", a banner over the app. */
@Composable
internal fun AppUpdateHost(vm: AppUpdateViewModel, content: @Composable () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val openUpdate = { openUpdatePage(context) }
    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            is AppUpdateUiState.ReadOnly -> Column(Modifier.fillMaxSize()) {
                UpdateRequiredBanner(current.minimumVersion, onUpdate = openUpdate, onDetails = vm::showUpdateScreen)
                Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) { content() }
            }
            else -> content()
        }
        val blocking = state as? AppUpdateUiState.Blocking
        if (blocking != null) {
            UpdateRequiredScreen(blocking.minimumVersion, onUpdate = openUpdate, onViewSavedData = vm::viewSavedData)
        }
    }
}

@Composable
internal fun UpdateRequiredScreen(minimumVersion: String?, onUpdate: () -> Unit, onViewSavedData: () -> Unit) {
    // Surface consumes touches, so nothing behind it can start a request.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(AppSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Update required", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                updateMessage(minimumVersion),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            AppButton(text = "Update", onClick = onUpdate, modifier = Modifier.fillMaxWidth())
            AppButton(
                text = "View saved data",
                onClick = onViewSavedData,
                style = AppButtonStyle.Text,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun UpdateRequiredBanner(minimumVersion: String?, onUpdate: () -> Unit, onDetails: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.statusBarsPadding().padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
        ) {
            Text(
                text = if (minimumVersion != null) "Update to $minimumVersion to get new data." else "Update to get new data.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            AppButton(text = "Details", onClick = onDetails, style = AppButtonStyle.Text, size = AppButtonSize.Small)
            AppButton(text = "Update", onClick = onUpdate, size = AppButtonSize.Small)
        }
    }
}

internal fun updateMessage(minimumVersion: String?): String {
    val required = if (minimumVersion != null) "version $minimumVersion or newer" else "a newer version"
    return "This version of Family Connect (${BuildConfig.VERSION_NAME}) is no longer supported. " +
        "Install $required to keep sharing and receiving updates. Your saved data stays readable."
}

private fun openUpdatePage(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.APP_UPDATE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser or store app: nothing else to open; the screen stays so the user can retry later.
    }
}
