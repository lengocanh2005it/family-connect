package com.familyconnect.app.ui.home.places

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.api.location.CheckInType
import com.familyconnect.app.ui.common.components.AppButton
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun CheckInScreen(vm: CheckInViewModel, onBack: () -> Unit, arrivedVm: ArrivedViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val arrived by arrivedVm.state.collectAsStateWithLifecycle()
    val sentArrivals = arrived.arrivals.mapNotNull { it.event }
    LaunchedEffect(sentArrivals, state) { vm.include(sentArrivals) }
    val context = LocalContext.current
    val busy = state is CheckInState.Loading
    val error = state as? CheckInState.Error
    val data = state.data
    val places = data?.places.orEmpty()
    val placeNames = places.associate { it.id to it.name }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val place = places.firstOrNull { it.id == selected }
    val canSubmit = !busy && error?.awaitingSubmission != true

    PlacesScreenLayout("Check-in & Timeline", onBack, busy, error?.message, vm::retry) {
        if (data != null) {
            if (places.isEmpty()) item { Text("Add a Saved Place before checking in or out.") }
            else item {
                Column {
                    AppButton(place?.name ?: "Choose a saved place", enabled = canSubmit, onClick = { choosing = true })
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        places.forEach { option ->
                            DropdownMenuItem(text = { Text(option.name) }, onClick = {
                                selected = option.id
                                choosing = false
                            })
                        }
                    }
                }
            }
            if (place != null) {
                item {
                    AppButton("Check-in (IN)", enabled = canSubmit, onClick = {
                        vm.submit(place.id, CheckInType.IN, context.locationPrecision())
                    })
                }
                item {
                    AppButton("Check-out (OUT)", enabled = canSubmit, onClick = {
                        vm.submit(place.id, CheckInType.OUT, context.locationPrecision())
                    })
                }
            }
        }
        // Outside the data block: the stored state of an Arrived shows even when the lists did not load.
        arrivedItems(arrived, place, arrivedVm::arrive, arrivedVm::retry)
        if (data != null) {
            item { AppButton("Refresh timeline", enabled = canSubmit, onClick = vm::refresh) }
            if (data.events.isEmpty()) item { Text("No check-ins yet.") }
            items(data.events, key = { it.id }) { event ->
                val member = data.names[event.userId] ?: "Unknown member"
                val name = event.placeId?.let(placeNames::get) ?: "Unavailable place"
                Column {
                    Text("$member · $name")
                    Text("${event.type} · ${event.source} · ${event.verification}")
                    Text(formatTime(event.createdAt))
                }
            }
            if (data.nextCursor != null) {
                item { AppButton("Load more", enabled = canSubmit, onClick = vm::loadMore) }
            }
        }
    }
    ArrivedConfirmation(arrived, arrivedVm::confirm, arrivedVm::cancel)
}

private fun Context.locationPrecision(): Boolean? {
    val manager = getSystemService(LocationManager::class.java) ?: return null
    if (!LocationManagerCompat.isLocationEnabled(manager)) return null
    fun has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    return when {
        has(Manifest.permission.ACCESS_FINE_LOCATION) -> true
        has(Manifest.permission.ACCESS_COARSE_LOCATION) -> false
        else -> null
    }
}

private fun formatTime(value: String): String = runCatching {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withZone(ZoneId.systemDefault()).format(Instant.parse(value))
}.getOrDefault(value)
