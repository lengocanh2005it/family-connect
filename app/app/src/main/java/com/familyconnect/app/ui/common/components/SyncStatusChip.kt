package com.familyconnect.app.ui.common.components

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.Send
import com.familyconnect.app.R
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme

internal enum class SyncStatus(@StringRes val label: Int) {
    Sending(R.string.common_sync_sending),
    Waiting(R.string.common_sync_waiting),
    Failed(R.string.common_sync_failed),
}

internal fun MessageStatus.syncStatus(): SyncStatus? = when (this) {
    MessageStatus.PENDING -> SyncStatus.Sending
    MessageStatus.QUEUED -> SyncStatus.Waiting
    MessageStatus.FAILED -> SyncStatus.Failed
    MessageStatus.SENT -> null
}

internal fun OutboxState.syncStatus(): SyncStatus? = when (this) {
    OutboxState.QUEUED -> SyncStatus.Waiting
    OutboxState.SENDING -> SyncStatus.Sending
    OutboxState.FAILED -> SyncStatus.Failed
    OutboxState.SENT -> null
}

@Composable
internal fun SyncStatusChip(
    status: SyncStatus,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onRetry: (() -> Unit)? = null,
    retryEnabled: Boolean = true,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
) {
    val failed = status == SyncStatus.Failed
    val retry = onRetry.takeIf { failed }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.then(
            if (retry == null) {
                Modifier
            } else {
                Modifier
                    .minimumInteractiveComponentSize()
                    .alpha(if (retryEnabled) 1f else DISABLED_ALPHA)
                    .clickable(enabled = retryEnabled, role = Role.Button, onClickLabel = stringResource(R.string.common_retry), onClick = retry)
            },
        ),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Surface(
            modifier = Modifier.testTag(SYNC_CHIP_TAG),
            shape = AppShapes.pill,
            color = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
            contentColor = if (failed) colors.onErrorContainer else colors.onSurfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(start = AppSpacing.small, end = if (retry != null) 2.dp else AppSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
            ) {
                Icon(status.icon(), contentDescription = null, modifier = Modifier.size(12.dp))
                Text(
                    stringResource(status.label),
                    modifier = Modifier.padding(vertical = AppSpacing.tiny),
                    style = MaterialTheme.typography.labelSmall,
                )
                if (retry != null) {
                    Surface(
                        modifier = Modifier.padding(vertical = 2.dp).testTag(SYNC_RETRY_TAG),
                        shape = AppShapes.pill,
                        color = colors.error,
                        contentColor = colors.onError,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = AppSpacing.small, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
                        ) {
                            Icon(Lucide.RotateCw, contentDescription = null, modifier = Modifier.size(12.dp))
                            Text(stringResource(R.string.common_retry), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (failed && detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.labelSmall,
                color = colors.error,
                textAlign = if (horizontalAlignment == Alignment.End) TextAlign.End else TextAlign.Start,
            )
        }
    }
}

private fun SyncStatus.icon(): ImageVector = when (this) {
    SyncStatus.Sending -> Lucide.Send
    SyncStatus.Waiting -> Lucide.Clock
    SyncStatus.Failed -> Lucide.CircleAlert
}

private const val DISABLED_ALPHA = 0.38f

internal const val SYNC_CHIP_TAG = "sync-status-chip"
internal const val SYNC_RETRY_TAG = "sync-status-retry"

@Preview(showBackground = true)
@Composable
private fun SyncStatusChipPreview() {
    FamilyConnectTheme {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            SyncStatusChip(SyncStatus.Sending)
            SyncStatusChip(SyncStatus.Waiting)
            SyncStatusChip(SyncStatus.Failed, detail = "No connection", onRetry = {})
        }
    }
}
