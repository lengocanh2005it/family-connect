package com.familyconnect.app.ui.home.familymap

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.composables.icons.lucide.Battery
import com.composables.icons.lucide.BatteryFull
import com.composables.icons.lucide.BatteryLow
import com.composables.icons.lucide.BatteryMedium
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.RulerDimensionLine
import com.composables.icons.lucide.X
import com.familyconnect.app.R
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.status.QuickStatusPill
import kotlin.math.roundToInt

internal val MemberCardMaxWidth = 420.dp
private const val LOW_BATTERY_PCT = 15
private const val MEDIUM_BATTERY_PCT = 50
private const val HIGH_BATTERY_PCT = 80

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemberCard(
    pin: MemberPin,
    modifier: Modifier = Modifier,
    canMeasure: Boolean = false,
    measuring: Boolean = false,
    route: MemberRouteUiState = MemberRouteUiState.Idle,
    onToggleMeasure: () -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    val now = LocalNow.current
    Surface(
        modifier = modifier.widthIn(max = MemberCardMaxWidth).fillMaxWidth(),
        shape = AppShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                AppAvatar(pin.displayName, Modifier.size(AvatarSize), pin.userId)
                Column(
                    modifier = Modifier.weight(1f).padding(start = AppSpacing.medium, top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = pin.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    QuickStatusPill(pin.quickStatus, Modifier.padding(vertical = 2.dp), showUntil = true, ownerName = pin.displayName)
                    Text(
                        text = pin.statusLine(now).resolve(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onClose != null) {
                    AppIconButton(onClick = onClose, size = AppButtonSize.Small) {
                        Icon(Lucide.X, contentDescription = stringResource(R.string.close), modifier = Modifier.size(18.dp))
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                FreshnessBadge(pin.freshnessAt(now), Modifier.align(Alignment.CenterVertically))
                pin.accuracyMeta(Modifier.align(Alignment.CenterVertically))
                pin.batteryMeta(Modifier.align(Alignment.CenterVertically))
            }
            if (measuring) DistanceInfo(route)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                AppButton(
                    text = stringResource(R.string.chat_now),
                    onClick = {},
                    modifier = Modifier.weight(1f),
                    leadingIcon = { Icon(Lucide.MessageCircle, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                AppIconButton(
                    onClick = onToggleMeasure,
                    modifier = Modifier.semantics { selected = measuring },
                    style = if (measuring) AppButtonStyle.Secondary else AppButtonStyle.Outlined,
                    enabled = canMeasure,
                ) {
                    Icon(
                        Lucide.RulerDimensionLine,
                        contentDescription = stringResource(if (measuring) R.string.hide_distance else R.string.measure_distance_from_me),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private val AvatarSize = 52.dp

@Composable
private fun DistanceInfo(route: MemberRouteUiState) {
    val title: String
    val subtitle: String
    when (route) {
        MemberRouteUiState.Idle -> return
        is MemberRouteUiState.Loading -> {
            title = stringResource(R.string.finding_route)
            subtitle = stringResource(R.string.distance_straight_line, formatDistance(route.straightMeters).resolve())
        }
        is MemberRouteUiState.Ready -> {
            title = "${formatDistance(route.route.distanceMeters).resolve()} · ${formatDuration(route.route.durationSeconds).resolve()}"
            subtitle = stringResource(R.string.by_car_from_you)
        }
        is MemberRouteUiState.Unavailable -> {
            title = formatDistance(route.straightMeters).resolve()
            subtitle = stringResource(R.string.straight_line_route_unavailable)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f), AppShapes.small)
            .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        if (route is MemberRouteUiState.Loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(Lucide.RulerDimensionLine, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun MemberPin.accuracyMeta(modifier: Modifier = Modifier) {
    val meters = accuracyMeters ?: return
    MetaItem(
        modifier = modifier,
        icon = Lucide.Crosshair,
        text = stringResource(if (isLowAccuracy) R.string.accuracy_label_low else R.string.accuracy_label, meters.roundToInt().toDouble()),
        tint = if (isLowAccuracy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun MemberPin.batteryLabel(): UiText? = batteryPct?.let {
    if (it < LOW_BATTERY_PCT) UiText(R.string.battery_low_at_update, it)
    else UiText(R.string.battery_at_update, it)
}

@Composable
private fun MemberPin.batteryMeta(modifier: Modifier = Modifier) {
    val level = batteryPct ?: return
    val label = batteryLabel()?.resolve() ?: return
    MetaItem(
        modifier = modifier,
        icon = when {
            level < LOW_BATTERY_PCT -> Lucide.BatteryLow
            level <= MEDIUM_BATTERY_PCT -> Lucide.BatteryMedium
            level <= HIGH_BATTERY_PCT -> Lucide.Battery
            else -> Lucide.BatteryFull
        },
        text = label,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MetaItem(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
private fun MemberCardPreview() {
    FamilyConnectTheme {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            PreviewMembers.forEach { MemberCard(it) }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 1000, fontScale = 1.5f)
@Composable
private fun MemberCardLargeFontPreview() {
    MemberCardPreview()
}
