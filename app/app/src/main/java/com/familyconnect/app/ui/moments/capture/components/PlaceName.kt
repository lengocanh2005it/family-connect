package com.familyconnect.app.ui.moments.capture.components

import android.content.Context
import android.location.Geocoder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.familyconnect.app.core.location.LocationFix
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberPlaceName(fix: LocationFix?): State<String?> {
    val context = LocalContext.current
    return produceState<String?>(null, fix) {
        value = null
        if (fix == null || !Geocoder.isPresent()) return@produceState
        value = try {
            withContext(Dispatchers.IO) { lookup(context, fix) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
}

@Suppress("DEPRECATION") // The async overload is API 33+; this runs on IO and works on every level.
private fun lookup(context: Context, fix: LocationFix): String? {
    val address = Geocoder(context, Locale.getDefault()).getFromLocation(fix.latitude, fix.longitude, 1)
        ?.firstOrNull() ?: return null
    return listOfNotNull(address.subLocality ?: address.thoroughfare, address.subAdminArea ?: address.locality)
        .distinct()
        .joinToString(", ")
        .ifBlank { address.adminArea }
}
