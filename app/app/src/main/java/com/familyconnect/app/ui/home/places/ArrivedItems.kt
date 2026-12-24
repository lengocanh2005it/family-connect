package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.familyconnect.app.R
import com.familyconnect.app.core.arrived.Arrival
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.SyncStatusChip
import com.familyconnect.app.ui.common.components.syncStatus
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.outboxFailureText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.share.ShareCard

/** The state of both halves of each recent Arrived. */
internal fun LazyListScope.arrivedItems(
    state: ArrivedState,
    onRetry: (String) -> Unit,
) {
    if (state is ArrivedState.NotStored) {
        item { Text(state.message.resolve(), color = MaterialTheme.colorScheme.error) }
    }
    items(state.arrivals, key = { "arrival-${it.checkInId}" }) { ArrivalStatus(it, onRetry) }
}

@Composable
private fun ArrivalStatus(arrival: Arrival, onRetry: (String) -> Unit) {
    ShareCard {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(stringResource(R.string.arrived_at, arrival.placeName), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Half(stringResource(R.string.arrived_check_in), arrival.checkIn, arrival.checkInFailure) { onRetry(arrival.checkInId) }
            Half(stringResource(R.string.arrived_message), arrival.message, arrival.messageFailure) { onRetry(arrival.messageId) }
        }
    }
}

@Composable
private fun Half(label: String, state: OutboxState, failure: String?, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        val status = state.syncStatus()
        // The retry button is its own TalkBack stop, so its detail names the half.
        if (status == null) Text(
            stringResource(R.string.arrived_sent),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else SyncStatusChip(
            status,
            detail = UiText(R.string.arrived_failure_detail, label, outboxFailureText(failure)).resolve(),
            onRetry = onRetry,
        )
    }
}

@Composable
internal fun ArrivedConfirmation(state: ArrivedState, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val place = (state as? ArrivedState.ConfirmPrivate)?.place ?: return
    AppDialog(
        title = stringResource(R.string.arrived_confirm_title),
        text = stringResource(R.string.arrived_confirm_body, place.name),
        confirmText = stringResource(R.string.arrived_confirm),
        onConfirm = onConfirm,
        onDismissRequest = onCancel,
        dismissText = stringResource(R.string.arrived_cancel),
        onDismiss = onCancel,
    )
}
