package com.familyconnect.app.ui.common.components

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.core.os.LocaleListCompat
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.util.Locale

/**
 * Two-option language picker: English and Tiếng Việt, with the current one marked.
 * Shown on the sign-in and register screens and in Settings.
 * Marks the language the app really shows, using the app_language_tag string resource.
 */
@Composable
fun LanguagePicker(
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    val shownTag = stringResource(R.string.app_language_tag)

    Column(
        modifier = modifier.selectableGroup(),
    ) {
        if (showTitle) {
            Text(
                text = stringResource(R.string.language),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = AppSpacing.small),
            )
        }
        LanguageOption(
            label = stringResource(R.string.language_english),
            isSelected = shownTag == "en",
            onClick = { setAppLocale(Locale.ENGLISH) },
        )
        LanguageOption(
            label = stringResource(R.string.language_vietnamese),
            isSelected = shownTag == "vi",
            onClick = { setAppLocale(Locale.forLanguageTag("vi")) },
        )
    }
}

private fun setAppLocale(locale: Locale?) {
    val locales = if (locale == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.create(locale)
    AppCompatDelegate.setApplicationLocales(locales)
}

@Composable
private fun LanguageOption(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = isSelected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .padding(vertical = AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (isSelected) {
            Icon(
                imageVector = Lucide.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
