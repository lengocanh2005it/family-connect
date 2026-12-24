package com.familyconnect.app.ui.status

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.model.activeAt
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.common.model.AppButtonStyle

@Composable
internal fun MyStatusButton(
    status: QuickStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = status.activeAt(LocalNow.current)
    AppButton(
        text = active?.text ?: stringResource(R.string.status_set_button),
        onClick = onClick,
        modifier = modifier.widthIn(max = 240.dp),
        style = AppButtonStyle.Elevated,
        maxLines = 1,
        leadingIcon = {
            if (active == null) {
                Icon(Lucide.MessageCircle, contentDescription = null)
            } else {
                Text(active.emoji ?: DEFAULT_STATUS_EMOJI, style = MaterialTheme.typography.titleMedium)
            }
        },
    )
}
