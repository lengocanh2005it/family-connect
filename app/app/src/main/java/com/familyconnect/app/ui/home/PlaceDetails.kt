package com.familyconnect.app.ui.home

import android.location.Location
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.location.straightLineMeters
import java.text.NumberFormat

internal fun rangeStatus(distance: Double?, radius: Int, accuracy: Float?): Int = when {
    distance == null -> R.string.place_unknown
    accuracy == null || accuracy !in 0f..100f -> R.string.place_low
    distance <= radius -> R.string.place_inside
    else -> R.string.place_outside
}

@Composable
internal fun PlaceDetails(place: SavedPlace, fix: Location?, dismiss: () -> Unit) {
    val distance = fix?.let { straightLineMeters(it.latitude, it.longitude, place.lat, place.lon) }
    val accuracy = fix?.takeIf { it.hasAccuracy() }?.accuracy
    val status = rangeStatus(distance, place.radius, accuracy)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(place.name) },
        text = {
            val radius = stringResource(R.string.place_radius, place.radius)
            val distanceText = distance?.let {
                val meters = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
                stringResource(R.string.place_distance, meters.format(it) + " m")
            }
            Text(listOfNotNull(radius, distanceText, stringResource(status)).joinToString("\n"))
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(android.R.string.ok)) }
        },
    )
}
