package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.ui.common.components.*
import com.familyconnect.app.ui.common.model.AppButtonStyle
import org.maplibre.android.geometry.LatLng

@Composable
internal fun SavedPlacesScreen(vm: SavedPlacesViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val busy = state is PlacesState.Loading
    val places = when (val current = state) {
        is PlacesState.Content -> current.places
        is PlacesState.Error -> current.places
        else -> emptyList()
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableStateOf("100") }
    var visibility by rememberSaveable { mutableStateOf(PlaceVisibility.PRIVATE) }
    var lat by rememberSaveable { mutableStateOf<Double?>(null) }
    var lon by rememberSaveable { mutableStateOf<Double?>(null) }
    val point = lat?.let { latitude -> lon?.let { LatLng(latitude, it) } }
    var validation by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state) {
        if (submitted && !busy) {
            submitted = false
            if (state is PlacesState.Content) {
                editing = false
                name = ""
                radius = "100"
                visibility = PlaceVisibility.PRIVATE
                lat = null
                lon = null
            }
        }
    }

    PlacesScreenLayout("Saved Places", onBack, busy, (state as? PlacesState.Error)?.message, vm::retry) {
        if (state == PlacesState.Empty) item { Text("Your family has no saved places yet.") }
        item {
            AppButton(if (editing) "Close form" else "Add a place", enabled = !busy, onClick = {
                editing = !editing
                validation = false
            })
        }
        if (editing) {
            item { AppTextField(name, { name = it }, "Name", enabled = !busy) }
            item { AppTextField(radius, { radius = it }, "Arrival radius (m)", enabled = !busy) }
            item {
                Column {
                    PlaceVisibility.entries.forEach { option ->
                        FilterChip(
                            selected = visibility == option,
                            onClick = { visibility = option },
                            enabled = !busy,
                            label = { Text(option.label()) },
                        )
                    }
                }
            }
            item {
                AppButton("Pick on map", enabled = !busy, onClick = { picking = true })
                point?.let { Text("%.5f, %.5f".format(it.latitude, it.longitude)) }
            }
            if (validation) item { Text("Enter a name of 1–100 characters, a radius of 1–10,000 m and pick a point.") }
            item {
                AppButton("Save place", enabled = !busy, onClick = {
                    submitted = point?.let {
                        vm.save(name, it.latitude, it.longitude, visibility, radius.toIntOrNull() ?: 0)
                    } == true
                    validation = !submitted
                })
            }
        }
        items(places, key = { it.id }) { place ->
            Column {
                Text(place.name)
                Text(place.visibility.label())
                if (vm.canDelete(place)) {
                    AppButton(
                        "Delete ${place.name}",
                        onClick = { deleting = place.id },
                        enabled = !busy,
                        style = AppButtonStyle.Destructive,
                    )
                }
            }
        }
    }

    if (picking) PlacePicker(point, onPicked = {
        lat = it.latitude
        lon = it.longitude
        picking = false
    }, onDismiss = { picking = false })

    places.firstOrNull { it.id == deleting }?.let { place ->
        AppDialog(
            title = "Delete saved place?",
            text = "Delete ${place.name}?",
            confirmText = "Delete",
            onConfirm = {
                deleting = null
                vm.delete(place)
            },
            onDismissRequest = { deleting = null },
            dismissText = "Cancel",
            onDismiss = { deleting = null },
        )
    }
}

private fun PlaceVisibility.label() = when (this) {
    PlaceVisibility.PRIVATE -> "PRIVATE · Only me"
    PlaceVisibility.SHARED -> "SHARED · Entire family"
}
