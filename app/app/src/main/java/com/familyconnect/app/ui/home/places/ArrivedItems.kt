package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.arrived.Arrival
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.SyncStatusChip
import com.familyconnect.app.ui.common.components.syncStatus
import com.familyconnect.app.ui.common.theme.AppSpacing

private object ArrivedText {
    const val ARRIVED = "Arrived"
    const val NOT_SAVED = "Arrived was not saved. Sign in again, then retry."
    const val CHECK_IN = "Manual check-in"
    const val MESSAGE = "Chat message"
    const val SENT = "Sent"
    const val CONFIRM_TITLE = "Share a private place?"
    const val CONFIRM = "Share and send"
    const val CANCEL = "Cancel"
    fun arrivedAt(name: String) = "Arrived at $name"
    fun confirmBody(name: String) = "\"$name\" is a private place. The whole family will see the name \"$name\" in the chat."
}

/** The Arrived action for the chosen [place], then the state of both halves of each recent Arrived. */
internal fun LazyListScope.arrivedItems(
    state: ArrivedState,
    place: SavedPlace?,
    onArrive: (SavedPlace) -> Unit,
    onRetry: (String) -> Unit,
) {
    if (place != null) item { AppButton(ArrivedText.ARRIVED, onClick = { onArrive(place) }) }
    if (state is ArrivedState.NotStored) {
        item { Text(ArrivedText.NOT_SAVED, color = MaterialTheme.colorScheme.error) }
    }
    items(state.arrivals, key = { "arrival-${it.checkInId}" }) { ArrivalStatus(it, onRetry) }
}

@Composable
private fun ArrivalStatus(arrival: Arrival, onRetry: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
        Text(ArrivedText.arrivedAt(arrival.placeName), style = MaterialTheme.typography.titleSmall)
        Half(ArrivedText.CHECK_IN, arrival.checkIn, arrival.checkInFailure) { onRetry(arrival.checkInId) }
        Half(ArrivedText.MESSAGE, arrival.message, arrival.messageFailure) { onRetry(arrival.messageId) }
    }
}

@Composable
private fun Half(label: String, state: OutboxState, failure: String?, onRetry: () -> Unit) {
    Row(
        Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        val status = state.syncStatus()
        // The retry button is its own TalkBack stop, so its detail names the half.
        if (status == null) Text(ArrivedText.SENT)
        else SyncStatusChip(status, detail = "$label: ${failure.orEmpty()}", onRetry = onRetry)
    }
}

@Composable
internal fun ArrivedConfirmation(state: ArrivedState, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val place = (state as? ArrivedState.ConfirmPrivate)?.place ?: return
    AppDialog(
        title = ArrivedText.CONFIRM_TITLE,
        text = ArrivedText.confirmBody(place.name),
        confirmText = ArrivedText.CONFIRM,
        onConfirm = onConfirm,
        onDismissRequest = onCancel,
        dismissText = ArrivedText.CANCEL,
        onDismiss = onCancel,
    )
}
