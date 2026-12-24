package com.familyconnect.app.ui.home.places

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.api.location.CheckInType
import com.familyconnect.app.api.location.CheckInSource
import com.familyconnect.app.api.location.CheckInVerification
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.resolve
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun CheckInScreen(vm: CheckInViewModel, onBack: () -> Unit, arrivedVm: ArrivedViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val arrived by arrivedVm.state.collectAsStateWithLifecycle()
    val sentArrivals = arrived.arrivals.mapNotNull { it.event }
    LaunchedEffect(sentArrivals, state) { vm.include(sentArrivals) }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    val busy = state is CheckInState.Loading
    val error = state as? CheckInState.Error
    val data = state.data
    val places = data?.places.orEmpty()
    val placeNames = places.associate { it.id to it.name }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val place = places.firstOrNull { it.id == selected }
    val canSubmit = !busy && error?.awaitingSubmission != true

    PlacesScreenLayout(stringResource(R.string.checkin_title), onBack, busy, error?.message?.resolve(), vm::retry) {
        if (data != null) {
            if (places.isEmpty()) item { Text(stringResource(R.string.checkin_add_saved_place_first)) }
            else item {
                Column {
                    AppButton(place?.name ?: stringResource(R.string.checkin_choose_place), enabled = canSubmit, onClick = { choosing = true })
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
                    AppButton(stringResource(R.string.checkin_action_in), enabled = canSubmit, onClick = {
                        vm.submit(place.id, CheckInType.IN, context.locationPrecision())
                    })
                }
                item {
                    AppButton(stringResource(R.string.checkin_action_out), enabled = canSubmit, onClick = {
                        vm.submit(place.id, CheckInType.OUT, context.locationPrecision())
                    })
                }
            }
        }
        // Outside the data block: the stored state of an Arrived shows even when the lists did not load.
        arrivedItems(arrived, place, arrivedVm::arrive, arrivedVm::retry)
        if (data != null) {
            item { AppButton(stringResource(R.string.checkin_refresh_timeline), enabled = canSubmit, onClick = vm::refresh) }
            if (data.events.isEmpty()) item { Text(stringResource(R.string.checkin_no_events)) }
            items(data.events, key = { it.id }) { event ->
                val member = data.names[event.userId] ?: stringResource(R.string.checkin_unknown_member)
                val name = event.placeId?.let(placeNames::get) ?: stringResource(R.string.checkin_place_unavailable)
                Column {
                    Text(stringResource(R.string.checkin_timeline_place_line, member, name))
                    Text(
                        stringResource(
                            R.string.checkin_timeline_metadata,
                            stringResource(event.type.labelRes),
                            stringResource(event.source.labelRes),
                            stringResource(event.verification.labelRes),
                        ),
                    )
                    Text(formatTime(event.createdAt, locale, is24Hour))
                }
            }
            if (data.nextCursor != null) {
                item { AppButton(stringResource(R.string.checkin_load_more), enabled = canSubmit, onClick = vm::loadMore) }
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

@Composable
private fun formatTime(value: String, locale: Locale, is24Hour: Boolean): String {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return value
    val zoned = instant.atZone(ZoneId.systemDefault())
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(zoned)
    val time = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm:ss" else "h:mm:ss a", locale).format(zoned)
    return stringResource(R.string.checkin_timeline_datetime, date, time)
}

private val CheckInType.labelRes: Int
    get() = when (this) {
        CheckInType.IN -> R.string.checkin_type_in
        CheckInType.OUT -> R.string.checkin_type_out
    }

private val CheckInSource.labelRes: Int
    get() = when (this) {
        CheckInSource.MANUAL -> R.string.checkin_source_manual
    }

private val CheckInVerification.labelRes: Int
    get() = when (this) {
        CheckInVerification.VERIFIED -> R.string.checkin_verification_verified
        CheckInVerification.UNVERIFIED -> R.string.checkin_verification_unverified
    }
