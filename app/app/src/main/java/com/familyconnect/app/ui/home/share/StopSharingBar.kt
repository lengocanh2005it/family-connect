package com.familyconnect.app.ui.home.share

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** F06/F07: shown on the map for the whole share, so Stop is always one tap away. */
@Composable
internal fun StopSharingBar(state: SharingStatusUiState.Sharing, onStop: () -> Unit, onDismissPause: () -> Unit) {
    val until = state.share.expiresAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    val now by produceState(Instant.now(), state.share.expiresAt) {
        while (true) {
            delay(TICK_MILLIS)
            value = Instant.now()
        }
    }
    Column {
        Surface(
            modifier = Modifier.padding(top = AppSpacing.small),
            shape = AppShapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.95f),
        ) {
            Row(Modifier.padding(start = AppSpacing.medium, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.padding(end = AppSpacing.medium)) {
                    Text(
                        "Sharing your location until $until · ${timeLeftText(state.share.expiresAt, now)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    // F07: never promise background updates.
                    Text(
                        "Updates only while FamilyConnect is open. They may stop when you leave the app.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.stopError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                }
                AppButton("Stop", onStop, size = AppButtonSize.Small, isLoading = state.stopping, enabled = !state.stopping)
            }
        }
        state.pausedFor?.let { paused ->
            Surface(
                modifier = Modifier.padding(top = AppSpacing.small),
                shape = AppShapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Row(Modifier.padding(start = AppSpacing.medium, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(pausedText(paused), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f, fill = false))
                    TextButton(onClick = onDismissPause) { Text("OK") }
                }
            }
        }
    }
}

private const val TICK_MILLIS = 15_000L
