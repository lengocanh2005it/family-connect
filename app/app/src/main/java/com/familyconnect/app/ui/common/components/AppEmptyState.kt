package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

/** A card for a screen with nothing to show, with an optional way forward. */
@Composable
internal fun AppEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    action: String? = null,
    onAction: () -> Unit = {},
    framed: Boolean = true,
) {
    Surface(Modifier.fillMaxWidth(), shape = AppShapes.card, color = if (framed) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent) {
        Column(Modifier.padding(AppSpacing.large), horizontalAlignment = Alignment.CenterHorizontally) {
            AppIconBadge(icon, size = 48.dp)
            Text(
                title,
                modifier = Modifier.padding(top = AppSpacing.medium),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                body,
                modifier = Modifier.padding(top = AppSpacing.tiny),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) AppButton(action, onAction, Modifier.padding(top = AppSpacing.regular))
        }
    }
}
