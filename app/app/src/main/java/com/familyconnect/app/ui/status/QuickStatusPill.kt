package com.familyconnect.app.ui.status

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.model.activeAt
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppAlertDialog
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.model.resolve
import java.time.Instant
import java.time.ZoneId

internal const val DEFAULT_STATUS_EMOJI = "💬"

@Composable
internal fun QuickStatusPill(
    status: QuickStatus?,
    modifier: Modifier = Modifier,
    now: Instant = LocalNow.current,
    showUntil: Boolean = false,
    ownerName: String? = null,
) {
    val active = status.activeAt(now) ?: return
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    val colors = MaterialTheme.colorScheme
    val fullUntil = untilLabel(active.expiresAt, now, ZoneId.systemDefault(), locale, is24Hour).resolve()
    val until = if (showUntil) fullUntil else null
    val accessibility = if (until == null) {
        stringResource(R.string.status_pill_accessibility, active.text)
    } else {
        stringResource(R.string.status_pill_accessibility_with_until, active.text, until)
    }
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        AppAlertDialog(
            title = ownerName ?: stringResource(R.string.status_quick_title),
            text = stringResource(R.string.status_full_dialog_text, active.emoji ?: DEFAULT_STATUS_EMOJI, active.text, fullUntil),
            onConfirm = { open = false },
            onDismissRequest = { open = false },
        )
    }
    Row(
        modifier = modifier
            .clickable(
                interactionSource = null,
                indication = null,
                onClickLabel = stringResource(R.string.status_see_full_status),
            ) { open = true }
            .background(colors.tertiaryContainer, AppShapes.pill)
            .padding(horizontal = AppSpacing.small + 2.dp, vertical = AppSpacing.tiny)
            .clearAndSetSemantics {
                contentDescription = accessibility
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny + 2.dp),
    ) {
        Text(active.emoji ?: DEFAULT_STATUS_EMOJI, style = MaterialTheme.typography.labelLarge)
        Text(
            text = active.text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = colors.onTertiaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (until != null) {
            Text(
                text = "· ${until.replaceFirstChar { it.lowercase() }}",
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onTertiaryContainer.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun QuickStatusPillPreview() {
    val now = Instant.parse("2026-12-12T10:00:00Z")
    FamilyConnectTheme {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            QuickStatusPill(QuickStatus("At school", "🏫", Instant.parse("2026-12-12T11:00:00Z")), now = now)
            QuickStatusPill(QuickStatus("Doing homework", null, Instant.parse("2026-12-12T17:00:00Z")), now = now, showUntil = true)
        }
    }
}
