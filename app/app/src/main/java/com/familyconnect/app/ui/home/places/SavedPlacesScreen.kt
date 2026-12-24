package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.R
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.ui.common.components.*
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve
import java.util.Locale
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

    val errorMessage = (state as? PlacesState.Error)?.message?.resolve()
    PlacesScreenLayout(stringResource(R.string.places_title), onBack, busy, errorMessage, vm::retry) {
        if (state == PlacesState.Empty) item { Text(stringResource(R.string.places_empty)) }
        item {
            AppButton(stringResource(if (editing) R.string.places_close_form else R.string.places_add), enabled = !busy, onClick = {
                editing = !editing
                validation = false
            })
        }
        if (editing) {
            item { AppTextField(name, { name = it }, stringResource(R.string.places_name), enabled = !busy) }
            item { AppTextField(radius, { radius = it }, stringResource(R.string.places_arrival_radius), enabled = !busy) }
            item {
                Column {
                    PlaceVisibility.entries.forEach { option ->
                        FilterChip(
                            selected = visibility == option,
                            onClick = { visibility = option },
                            enabled = !busy,
                            label = { Text(stringResource(option.labelRes)) },
                        )
                    }
                }
            }
            item {
                AppButton(stringResource(R.string.places_pick_on_map), enabled = !busy, onClick = { picking = true })
                point?.let { Text(String.format(Locale.ROOT, "%.5f, %.5f", it.latitude, it.longitude)) }
            }
            if (validation) item { Text(stringResource(R.string.places_validation)) }
            item {
                AppButton(stringResource(R.string.places_save), enabled = !busy, onClick = {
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
                Text(stringResource(place.visibility.labelRes))
                if (vm.canDelete(place)) {
                    AppButton(
                        stringResource(R.string.places_delete_named, place.name),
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
            title = stringResource(R.string.places_delete_title),
            text = stringResource(R.string.places_delete_confirmation, place.name),
            confirmText = stringResource(R.string.places_delete),
            onConfirm = {
                deleting = null
                vm.delete(place)
            },
            onDismissRequest = { deleting = null },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { deleting = null },
        )
    }
}

private val PlaceVisibility.labelRes: Int
    get() = when (this) {
        PlaceVisibility.PRIVATE -> R.string.places_private
        PlaceVisibility.SHARED -> R.string.places_shared
    }
