package com.familyconnect.app.ui.home.places

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.familyconnect.app.R
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.ui.common.components.*
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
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
        if (editing) item(key = "form") {
            ShareCard(Modifier.animateItem()) {
                Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.regular)) {
                    AppTextField(name, { name = it }, stringResource(R.string.places_name_example), label = stringResource(R.string.places_name), enabled = !busy)
                    AppTextField(
                        radius, { radius = it }, "100",
                        label = stringResource(R.string.places_arrival_radius),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Column {
                        SectionLabel(stringResource(R.string.places_visibility_label))
                        AppSegmentedControl(
                            options = PlaceVisibility.entries.map { stringResource(it.labelRes) },
                            selectedIndex = visibility.ordinal,
                            onSelect = { visibility = PlaceVisibility.entries[it] },
                            enabled = !busy,
                        )
                    }
                }
                PointRow(point, enabled = !busy) { picking = true }
                Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    if (validation) Text(
                        stringResource(R.string.places_validation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    AppButton(
                        stringResource(R.string.places_save),
                        onClick = {
                            submitted = point?.let {
                                vm.save(name, it.latitude, it.longitude, visibility, radius.toIntOrNull() ?: 0)
                            } == true
                            validation = !submitted
                        },
                        modifier = Modifier.fillMaxWidth(),
                        size = AppButtonSize.Large,
                        enabled = !busy,
                    )
                    AppButton(
                        stringResource(R.string.action_cancel),
                        onClick = {
                            editing = false
                            validation = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        style = AppButtonStyle.Text,
                        enabled = !busy,
                    )
                }
            }
        } else item(key = "add") {
            AppButton(
                stringResource(R.string.places_add),
                onClick = {
                    editing = true
                    validation = false
                },
                modifier = Modifier.animateItem().fillMaxWidth(),
                size = AppButtonSize.Large,
                enabled = !busy,
                leadingIcon = { Icon(Lucide.Plus, contentDescription = null, Modifier.size(20.dp)) },
            )
        }
        if (state == PlacesState.Empty && !editing) item(key = "empty") {
            AppEmptyState(Lucide.MapPin, stringResource(R.string.places_empty), stringResource(R.string.places_empty_body), framed = false)
        }
        if (places.isNotEmpty()) item(key = "places") {
            ShareCard(Modifier.animateItem().animateContentSize()) {
                places.forEachIndexed { index, place ->
                    if (index > 0) AppRowDivider(40.dp)
                    PlaceRow(place, onDelete = if (vm.canDelete(place)) ({ deleting = place.id }) else null, enabled = !busy)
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

/** Opens the map picker, and shows the chosen point once there is one. */
@Composable
private fun PointRow(point: LatLng?, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppIconBadge(Lucide.MapPin, highlighted = point != null)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.places_pick_on_map), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            point?.let {
                Text(
                    String.format(Locale.ROOT, "%.5f, %.5f", it.latitude, it.longitude),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(Lucide.ChevronRight, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun PlaceRow(place: SavedPlace, onDelete: (() -> Unit)?, enabled: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = AppSpacing.regular, end = AppSpacing.small, top = AppSpacing.medium, bottom = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppIconBadge(Lucide.MapPin, highlighted = place.visibility == PlaceVisibility.SHARED)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(place.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.places_row_detail, stringResource(place.visibility.labelRes), place.radius),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onDelete != null) AppIconButton(onClick = onDelete, enabled = enabled) {
            Icon(
                Lucide.Trash2,
                contentDescription = stringResource(R.string.places_delete_named, place.name),
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}
