package com.familyconnect.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonStyle

@Composable
internal fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onContext: () -> Unit = {},
    onTemplate: (() -> Unit)? = null,
) {
    val signingOut by vm.signingOut.collectAsStateWithLifecycle()
    AppScreenLayout(vm.title, onBack) {
        if (BuildConfig.DEBUG && onTemplate != null) {
            item { AppButton("State demo", onClick = onTemplate) }
        }
        item { Text(vm.privacyTitle, style = MaterialTheme.typography.headlineSmall) }
        item { Text(vm.privacyDescription) }
        item {
            Surface(shape = AppShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column(Modifier.padding(AppSpacing.regular)) {
                    Text(vm.sharingTitle, style = MaterialTheme.typography.titleMedium)
                    Text(vm.sharingDescription)
                }
            }
        }
        item { AppButton("Context", onClick = onContext, style = AppButtonStyle.Secondary) }
        item {
            AppButton("Sign out", onClick = vm::signOut, style = AppButtonStyle.Destructive, isLoading = signingOut)
        }
    }
}
