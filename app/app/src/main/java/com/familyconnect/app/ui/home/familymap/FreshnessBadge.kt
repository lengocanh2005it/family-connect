package com.familyconnect.app.ui.home.familymap

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.familyconnect.app.R
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.ui.common.formatting.formatAge
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import java.time.Instant

internal data class FreshnessStyle(
    val label: String,
    val dotColor: Color,
    val containerColor: Color,
    val contentColor: Color,
)

private val LiveGreen = Color(0xFF2E9E5B)
private val LiveContainer = Color(0xFFE3F4E8)
private val LiveContent = Color(0xFF1D6B3D)
private val LastSeenAmber = Color(0xFFC98A00)
private val LastSeenContainer = Color(0xFFFCF0D2)
private val LastSeenContent = Color(0xFF7A5300)

@Composable
internal fun Freshness.style(): FreshnessStyle {
    val colors = MaterialTheme.colorScheme
    return when (this) {
        Freshness.FRESH -> FreshnessStyle(stringResource(R.string.freshness_live), LiveGreen, LiveContainer, LiveContent)
        Freshness.STALE -> FreshnessStyle(stringResource(R.string.freshness_last_seen), LastSeenAmber, LastSeenContainer, LastSeenContent)
        Freshness.UNKNOWN ->
            FreshnessStyle(stringResource(R.string.freshness_locating), colors.outline, colors.surfaceContainerHigh, colors.onSurfaceVariant)
        Freshness.SHARING_OFF ->
            FreshnessStyle(stringResource(R.string.freshness_sharing_off), colors.outline, colors.surfaceContainer, colors.onSurfaceVariant)
        Freshness.NOT_SHARING ->
            FreshnessStyle(stringResource(R.string.freshness_not_sharing), colors.outlineVariant, colors.surfaceContainer, colors.onSurfaceVariant)
    }
}

internal fun MemberPin.statusLine(context: Context, now: Instant): String = when (freshnessAt(now)) {
    Freshness.FRESH, Freshness.STALE -> updatedLine(context, R.string.updated_prefix, now)
        ?: context.getString(R.string.location_received)
    Freshness.UNKNOWN -> context.getString(R.string.sharing_on_waiting)
    Freshness.SHARING_OFF -> listOfNotNull(
        context.getString(R.string.stopped_sharing),
        updatedLine(context, R.string.last_update_prefix, now),
    ).joinToString(" · ")
    Freshness.NOT_SHARING -> context.getString(R.string.not_sharing_location)
}

internal fun MemberPin.markerAgeLabel(context: Context, now: Instant): String? =
    receivedAt?.let { formatAge(it, now).resolve(context) }

private fun MemberPin.updatedLine(context: Context, prefixResId: Int, now: Instant): String? =
    receivedAt?.let { age ->
        "${context.getString(prefixResId)} ${formatAge(age, now).resolve(context)}"
    }

@Composable
internal fun FreshnessBadge(freshness: Freshness, modifier: Modifier = Modifier) {
    val style = freshness.style()
    Row(
        modifier = modifier
            .background(style.containerColor, AppShapes.pill)
            .padding(horizontal = AppSpacing.small, vertical = AppSpacing.tiny),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
    ) {
        Box(Modifier.size(AppSpacing.small).background(style.dotColor, AppShapes.pill))
        Text(style.label, style = MaterialTheme.typography.labelSmall, color = style.contentColor)
    }
}

@Preview(showBackground = true)
@Composable
private fun FreshnessBadgePreview() {
    FamilyConnectTheme {
        Column(
            modifier = Modifier.padding(AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
        ) {
            Freshness.entries.forEach { FreshnessBadge(it) }
        }
    }
}
