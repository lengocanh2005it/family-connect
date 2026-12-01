package com.familyconnect.app.ui.places

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.CheckinType
import com.familyconnect.app.dto.PlaceVisibility
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.feedMessage

@Composable
internal fun PlacesScreen(vm: PlacesViewModel, onBack: () -> Unit, onTimeline: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(vm) { vm.notices.collect { toast.show(it) } }
    val ready = state as? PlacesUiState.Ready
    AppScreenLayout("Places", onBack, actions = {
        AppIconButton(onClick = onTimeline) { Icon(Lucide.History, "Check-in timeline") }
        if (ready != null) AppIconButton(onClick = vm::newPlace) { Icon(Lucide.Plus, "Add a place") }
    }) {
        when (val current = state) {
            PlacesUiState.Loading -> item { CircularProgressIndicator() }
            PlacesUiState.NoFamily -> item { Text("Join or create a family to save places.") }
            is PlacesUiState.Failed -> item {
                Text(current.error.feedMessage())
                AppButton("Try again", vm::load)
            }
            is PlacesUiState.Ready -> {
                item {
                    Text("Check in by hand when you arrive or leave. Your current location is sent only if you already allowed it, so the server can verify it.", style = MaterialTheme.typography.bodySmall)
                }
                current.last?.let { item { LastCheckin(it) } }
                current.failed?.let { item { AppButton("Check-in not sent. Retry", vm::retryCheckin, style = AppButtonStyle.Outlined) } }
                if (current.places.isEmpty()) item { Text("No places yet. Add Home, School or a favourite place.") }
                items(current.places, key = { it.id }) { place ->
                    PlaceRow(place, mine = place.createdBy == current.context.myUserId, sending = current.sending == place.id, busy = current.sending != null, vm)
                }
            }
        }
    }
    ready?.editor?.let { PlaceEditorDialog(it, vm) }
}

@Composable
private fun PlaceRow(place: SavedPlaceResponse, mine: Boolean, sending: Boolean, busy: Boolean, vm: PlacesViewModel) {
    Card(shape = AppShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(place.name, fontWeight = FontWeight.Bold)
            Text(if (place.visibility == PlaceVisibility.SHARED) "Shared with the family" else "Private: only you see it", style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                AppButton("Check in", { vm.checkin(place.id, CheckinType.IN) }, enabled = !busy, isLoading = sending)
                AppButton("Check out", { vm.checkin(place.id, CheckinType.OUT) }, style = AppButtonStyle.Outlined, enabled = !busy)
            }
            if (mine) Row {
                AppButton("Edit", { vm.editPlace(place.id) }, style = AppButtonStyle.Text)
                AppButton("Delete", { vm.deletePlace(place.id) }, style = AppButtonStyle.Text)
            }
        }
    }
}

@Composable
private fun LastCheckin(checkin: CheckinResponse) {
    val action = if (checkin.type == CheckinType.OUT) "Checked out of" else "Checked in at"
    Text("$action ${checkin.placeName}", fontWeight = FontWeight.Bold)
    CheckinLabels(checkin)
}

/** The honest labels of F09/T07: always the source (MANUAL) and the server's verification result. */
@Composable
internal fun CheckinLabels(checkin: CheckinResponse) {
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        AssistChip(onClick = {}, enabled = false, label = { Text(checkin.source) })
        AssistChip(onClick = {}, enabled = false, label = { Text(checkin.verification) })
    }
}

@Composable
private fun PlaceEditorDialog(editor: PlaceEditor, vm: PlacesViewModel) {
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = vm::closeEditor,
        title = { Text(if (editor.placeId == null) "Add a place" else "Edit place") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                AppTextField(editor.name, { v -> vm.updateEditor { it.copy(name = v) } }, "Name, e.g. Home")
                AppTextField(editor.lat, { v -> vm.updateEditor { it.copy(lat = v) } }, "Latitude", keyboardOptions = decimal)
                AppTextField(editor.lon, { v -> vm.updateEditor { it.copy(lon = v) } }, "Longitude", keyboardOptions = decimal)
                AppButton("Use my current location", vm::useCurrentLocation, style = AppButtonStyle.Text, leadingIcon = { Icon(Lucide.LocateFixed, null) })
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    AppChoiceChip("Private", editor.visibility == PlaceVisibility.PRIVATE, { vm.updateEditor { it.copy(visibility = PlaceVisibility.PRIVATE) } })
                    AppChoiceChip("Shared", editor.visibility == PlaceVisibility.SHARED, { vm.updateEditor { it.copy(visibility = PlaceVisibility.SHARED) } })
                }
                editor.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { AppButton("Save", vm::save, isLoading = editor.saving) },
        dismissButton = { AppButton("Cancel", vm::closeEditor, style = AppButtonStyle.Text) },
    )
}
