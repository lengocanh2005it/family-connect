package com.familyconnect.app.ui.home.familymap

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
import androidx.compose.ui.tooling.preview.Preview
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.offline.OfflineText
import java.time.Duration
import java.time.Instant
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme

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
        Freshness.FRESH -> FreshnessStyle("Live", LiveGreen, LiveContainer, LiveContent)
        Freshness.STALE -> FreshnessStyle("Last seen", LastSeenAmber, LastSeenContainer, LastSeenContent)
        Freshness.UNKNOWN ->
            FreshnessStyle("Locating", colors.outline, colors.surfaceContainerHigh, colors.onSurfaceVariant)
        Freshness.SHARING_OFF ->
            FreshnessStyle("Sharing off", colors.outline, colors.surfaceContainer, colors.onSurfaceVariant)
        Freshness.NOT_SHARING ->
            FreshnessStyle("Not sharing", colors.outlineVariant, colors.surfaceContainer, colors.onSurfaceVariant)
    }
}

internal fun MemberPin.statusLine(now: Instant = Instant.now()): String = when (freshness) {
    Freshness.FRESH -> updatedLine() ?: "Location received"
    // A stale marker says how old it is (#41).
    Freshness.STALE -> receivedAt?.let { "Last seen ${OfflineText.ago(Duration.between(it, now))} · ${it.toDisplayDateTime()}" }
        ?: "Location received"
    Freshness.UNKNOWN -> "Sharing on · waiting for the first location"
    Freshness.SHARING_OFF -> listOfNotNull("Stopped sharing", updatedLine("last update")).joinToString(" · ")
    Freshness.NOT_SHARING -> "Not sharing their location with you"
}

private fun MemberPin.updatedLine(prefix: String = "Updated"): String? =
    receivedAt?.let { "$prefix ${it.toDisplayDateTime()}" }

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
