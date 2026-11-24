package com.familyconnect.app.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing

@Composable
internal fun SettingsScreen(vm: SettingsViewModel, onBack: () -> Unit, onTemplate: (() -> Unit)? = null) {
    AppScreenLayout(vm.title, onBack) {
        if (BuildConfig.DEBUG && onTemplate != null) {
            item { AppButton("Màn mẫu trạng thái", onClick = onTemplate) }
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
    }
}
