package com.familyconnect.app.ui.moments.capture.components

import android.content.Context
import android.location.Geocoder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.ui.common.formatting.isLowAccuracy
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The name of the place at [fix], null until it is known or when it can't be found (offline, no geocoder).
 * Saved with the position it belongs to, so a list row that scrolls back does not look it up again.
 */
@Composable
internal fun rememberPlaceName(fix: LocationFix?, withStreet: Boolean = false): State<String?> {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return key(fix?.latitude, fix?.longitude, withStreet, locale.toLanguageTag()) {
        val name = rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(locale) {
            if (name.value != null) return@LaunchedEffect
            if (fix == null || !Geocoder.isPresent()) return@LaunchedEffect
            name.value = try {
                withContext(Dispatchers.IO) { lookup(context, fix, withStreet, locale) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
        name
    }
}

/** The place of a shared snapshot, with its street when the snapshot is precise enough to tell. */
@Composable
internal fun rememberPlaceName(snapshot: LocationSnapshotDto): State<String?> =
    rememberPlaceName(snapshot.toFix(), withStreet = !snapshot.isLowAccuracy)

internal fun LocationSnapshotDto.toFix() = LocationFix(lat, lon, accuracy.toFloat())

@Suppress("DEPRECATION") // The async overload is API 33+; this runs on IO and works on every level.
private fun lookup(context: Context, fix: LocationFix, withStreet: Boolean, locale: Locale): String? {
    val address = Geocoder(context, locale).getFromLocation(fix.latitude, fix.longitude, 1)
        ?.firstOrNull() ?: return null
    val street = address.thoroughfare?.takeUnless { it.equals("Unnamed Road", ignoreCase = true) }
    return formatPlaceName(
        street,
        address.subLocality,
        address.subAdminArea,
        address.locality,
        address.adminArea,
        withStreet,
    )
}

internal fun formatPlaceName(
    street: String?,
    subLocality: String?,
    subAdminArea: String?,
    locality: String?,
    adminArea: String?,
    withStreet: Boolean,
): String? = listOfNotNull(street.takeIf { withStreet }, subLocality, subAdminArea ?: locality)
    .distinct()
    .joinToString(", ")
    .ifBlank { adminArea }
