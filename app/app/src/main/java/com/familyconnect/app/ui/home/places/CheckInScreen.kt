package com.familyconnect.app.ui.home.places

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.History
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.RefreshCw
import com.familyconnect.app.R
import com.familyconnect.app.api.location.CheckInEvent
import com.familyconnect.app.api.location.CheckInSource
import com.familyconnect.app.api.location.CheckInType
import com.familyconnect.app.api.location.CheckInVerification
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppEmptyState
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppRowDivider
import com.familyconnect.app.ui.common.components.STACK_FONT_SCALE
import com.familyconnect.app.ui.common.components.rememberTapHaptic
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.home.share.SectionLabel
import com.familyconnect.app.ui.home.share.ShareCard
import java.time.Instant
import java.time.LocalDate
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
    CheckInContent(
        state = state,
        arrived = arrived,
        onBack = onBack,
        onRefresh = vm::refresh,
        onRetry = vm::retry,
        onSubmit = { place, type -> vm.submit(place.id, type, context.locationPrecision()) },
        onLoadMore = vm::loadMore,
        onArrive = arrivedVm::arrive,
        onRetryArrival = arrivedVm::retry,
    )
    ArrivedConfirmation(arrived, arrivedVm::confirm, arrivedVm::cancel)
}

@Composable
internal fun CheckInContent(
    state: CheckInState,
    arrived: ArrivedState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSubmit: (SavedPlace, CheckInType) -> Unit,
    onLoadMore: () -> Unit,
    onArrive: (SavedPlace) -> Unit,
    onRetryArrival: (String) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val busy = state is CheckInState.Loading
    val error = state as? CheckInState.Error
    val data = state.data
    val places = data?.places.orEmpty()
    val today = stringResource(R.string.inbox_today)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val place = places.firstOrNull { it.id == selected }
    val canSubmit = !busy && error?.awaitingSubmission != true

    PlacesScreenLayout(
        stringResource(R.string.checkin_title), onBack, busy, error?.message?.resolve(), onRetry,
        actions = {
            AppIconButton(onClick = onRefresh, enabled = canSubmit) {
                Icon(Lucide.RefreshCw, contentDescription = stringResource(R.string.checkin_refresh_timeline))
            }
        },
    ) {
        if (data != null) item(key = "actions") {
            if (places.isEmpty()) {
                AppEmptyState(Lucide.MapPin, stringResource(R.string.checkin_no_places_title), stringResource(R.string.checkin_add_saved_place_first))
            } else {
                CheckInCard(places, place, canSubmit, onSelect = { selected = it.id }, onArrive, onSubmit)
            }
        }
        // Outside the data block: the stored state of an Arrived shows even when the lists did not load.
        arrivedItems(arrived, onRetryArrival)
        if (data != null) {
            if (data.events.isEmpty()) item(key = "no-events") {
                AppEmptyState(Lucide.History, stringResource(R.string.checkin_no_events), stringResource(R.string.checkin_no_events_body), framed = false)
            }
            val placeNames = places.associate { it.id to it.name }
            // ponytail: one lazy item per day; split into rows if a single day ever holds hundreds of check-ins.
            data.events.groupBy { it.createdAt.toLocalDay() }.forEach { (day, events) ->
                item(key = "day-$day") {
                    Column(Modifier.animateItem().animateContentSize()) {
                        SectionLabel(day.label(today, locale))
                        ShareCard {
                            events.forEachIndexed { index, event ->
                                if (index > 0) AppRowDivider(40.dp)
                                TimelineRow(
                                    event,
                                    member = data.names[event.userId] ?: stringResource(R.string.checkin_unknown_member),
                                    place = event.placeId?.let(placeNames::get) ?: stringResource(R.string.checkin_place_unavailable),
                                    time = formatTime(event.createdAt, locale, is24Hour),
                                )
                            }
                        }
                    }
                }
            }
            if (data.nextCursor != null) item(key = "more") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AppButton(stringResource(R.string.checkin_load_more), onLoadMore, style = AppButtonStyle.Text, enabled = canSubmit)
                }
            }
        }
    }
}

/** Choosing the place, then one main action (Arrived also tells the family) and the two quieter ones. */
@Composable
private fun CheckInCard(
    places: List<SavedPlace>,
    place: SavedPlace?,
    canSubmit: Boolean,
    onSelect: (SavedPlace) -> Unit,
    onArrive: (SavedPlace) -> Unit,
    onSubmit: (SavedPlace, CheckInType) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    ShareCard {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canSubmit, role = Role.DropdownList) { choosing = true }
                    .heightIn(min = 72.dp)
                    .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
            ) {
                AppIconBadge(Lucide.MapPin, highlighted = place != null)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.checkin_place_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        place?.name ?: stringResource(R.string.checkin_choose_place),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Icon(Lucide.ChevronDown, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
            }
            DropdownMenu(
                expanded = choosing,
                onDismissRequest = { choosing = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                places.forEach { option ->
                    DropdownMenuItem(text = { Text(option.name) }, onClick = {
                        onSelect(option)
                        choosing = false
                    })
                }
            }
        }
        Column(
            Modifier.padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
        ) {
            val haptic = rememberTapHaptic()
            AppButton(
                stringResource(R.string.arrived_action), { haptic(); place?.let(onArrive) }, Modifier.fillMaxWidth(),
                size = AppButtonSize.Large, enabled = place != null,
            )
            Text(
                stringResource(R.string.checkin_arrived_hint),
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            val checkIn = @Composable { modifier: Modifier ->
                AppButton(
                    stringResource(R.string.checkin_action_in), { haptic(); place?.let { onSubmit(it, CheckInType.IN) } }, modifier,
                    style = AppButtonStyle.Outlined, enabled = canSubmit && place != null,
                )
            }
            val checkOut = @Composable { modifier: Modifier ->
                AppButton(
                    stringResource(R.string.checkin_action_out), { haptic(); place?.let { onSubmit(it, CheckInType.OUT) } }, modifier,
                    style = AppButtonStyle.Outlined, enabled = canSubmit && place != null,
                )
            }
            // Side by side the labels break inside a word at the largest text sizes.
            if (LocalDensity.current.fontScale > STACK_FONT_SCALE) {
                checkIn(Modifier.fillMaxWidth())
                checkOut(Modifier.fillMaxWidth())
            } else {
                Row(Modifier.padding(top = AppSpacing.tiny), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    checkIn(Modifier.weight(1f))
                    checkOut(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TimelineRow(event: CheckInEvent, member: String, place: String, time: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppIconBadge(if (event.type == CheckInType.IN) Lucide.LogIn else Lucide.LogOut, highlighted = event.type == CheckInType.IN)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(member, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.checkin_timeline_place_line, stringResource(event.type.labelRes), place),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.checkin_timeline_metadata, stringResource(event.source.labelRes), stringResource(event.verification.labelRes)),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
        Text(time, style = MaterialTheme.typography.bodySmall, color = muted)
    }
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

private fun String.toLocalDay(): LocalDate? = runCatching { Instant.parse(this).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()

private fun LocalDate?.label(today: String, locale: Locale): String = when (this) {
    null -> ""
    LocalDate.now() -> today
    else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(this)
}

private fun formatTime(value: String, locale: Locale, is24Hour: Boolean): String {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return value
    return DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale).format(instant.atZone(ZoneId.systemDefault()))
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

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun CheckInContentPreview() {
    val now = Instant.now()
    val place = SavedPlace("p", "f", "u", now.toString(), "School", null, 10.77, 106.7, 100, PlaceVisibility.SHARED)
    val events = listOf(
        CheckInEvent("1", "f", "u", "p", CheckInType.IN, CheckInSource.MANUAL, CheckInVerification.VERIFIED, now.toString()),
        CheckInEvent("2", "f", "v", "p", CheckInType.OUT, CheckInSource.MANUAL, CheckInVerification.UNVERIFIED, now.minusSeconds(90_000).toString()),
    )
    FamilyConnectTheme {
        CheckInContent(
            CheckInState.Content(CheckInData(listOf(place), mapOf("u" to "An", "v" to "Nguyen Thi Hong Nhung"), events, "next")),
            ArrivedState.Ready(emptyList()), {}, {}, {}, { _, _ -> }, {}, {}, {},
        )
    }
}
