package com.familyconnect.app.ui.moments.capture.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.PlaceState
import kotlin.math.roundToInt

@Composable
internal fun CaptureLocationSection(
    place: PlaceState,
    placeName: String?,
    onToggle: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            Icon(
                Lucide.MapPin,
                null,
                Modifier.size(20.dp),
                tint = if (place is PlaceState.Attached) colors.onSurface else colors.onSurfaceVariant,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    title(place, placeName),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle(place)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (place is PlaceState.Failed) colors.error else colors.onSurfaceVariant,
                    )
                }
            }
            if (place is PlaceState.Failed) TextButton(onClick = onRetry) { Text("Retry") }
            Switch(checked = place != PlaceState.Off, onCheckedChange = onToggle)
        }
        AnimatedVisibility(
            visible = place is PlaceState.Attached,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            (place as? PlaceState.Attached)?.let { CaptureMiniMap(it.fix, Modifier.fillMaxWidth().height(120.dp)) }
        }
    }
}

private fun title(place: PlaceState, placeName: String?): String = when (place) {
    is PlaceState.Attached -> placeName ?: "Location added"
    else -> "Add location"
}

private fun subtitle(place: PlaceState): String? = when (place) {
    PlaceState.Off -> null
    PlaceState.Waiting -> "Added when you take the photo"
    PlaceState.Locating -> "Finding where you are…"
    is PlaceState.Failed -> place.message
    is PlaceState.Attached -> buildString {
        append(if (place.precise) "Precise" else "Approximate")
        place.fix.accuracyMeters?.let { append(" · ±${it.roundToInt()} m") }
    }
}
