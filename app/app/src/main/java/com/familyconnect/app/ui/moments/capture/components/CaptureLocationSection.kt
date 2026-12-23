package com.familyconnect.app.ui.moments.capture.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import com.familyconnect.app.ui.common.theme.AppShapes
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Pencil
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.PLACE_NAME_MAX_LENGTH
import com.familyconnect.app.ui.moments.capture.PlaceState
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.R
import kotlin.math.roundToInt

@Composable
internal fun CaptureLocationSection(
    place: PlaceState,
    detectedName: String?,
    customName: String?,
    onToggle: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onRename: (String) -> Unit,
    renameEnabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val locationLabel = stringResource(R.string.moments_add_location)
    val attached = place is PlaceState.Attached
    var renameRequested by rememberSaveable { mutableStateOf(false) }
    val renaming = renameRequested && attached && renameEnabled
    LaunchedEffect(attached) { if (!attached) renameRequested = false }

    Surface(
        Modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = colors.surfaceContainerLowest,
    ) {
        Column(Modifier.padding(AppSpacing.medium), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                val badge by animateColorAsState(if (attached) colors.secondaryContainer else colors.surfaceContainer, label = "place-badge")
                Box(Modifier.size(40.dp).background(badge, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(
                        Lucide.MapPin,
                        null,
                        Modifier.size(20.dp),
                        tint = if (attached) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title(place, customName ?: detectedName),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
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
                if (attached && renameEnabled && !renaming) {
                    AppIconButton(onClick = { renameRequested = true }, size = AppButtonSize.Small) {
                        Icon(Lucide.Pencil, contentDescription = stringResource(R.string.moments_rename_place), Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    }
                }
                if (place is PlaceState.Failed) TextButton(onClick = onRetry) { Text(stringResource(R.string.moments_try_again)) }
                Switch(
                    checked = place != PlaceState.Off,
                    onCheckedChange = onToggle,
                    modifier = Modifier.semantics { contentDescription = locationLabel },
                )
            }
            AnimatedVisibility(
                visible = renaming,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                PlaceNameField(
                    initial = customName.orEmpty(),
                    detectedName = detectedName,
                    onDone = { name ->
                        onRename(name)
                        renameRequested = false
                    },
                )
            }
            AnimatedVisibility(
                visible = attached,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                (place as? PlaceState.Attached)?.let {
                    CaptureMiniMap(it.fix, Modifier.fillMaxWidth().height(120.dp))
                }
            }
        }
    }
}

@Composable
private fun PlaceNameField(initial: String, detectedName: String?, onDone: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        AppTextField(
            value = draft,
            onValueChange = { draft = it.take(PLACE_NAME_MAX_LENGTH) },
            placeholder = detectedName ?: stringResource(R.string.moments_name_place),
            modifier = Modifier.weight(1f).focusRequester(focus),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(draft) }),
        )
        AppIconButton(onClick = { onDone(draft) }) { Icon(Lucide.Check, contentDescription = stringResource(R.string.moments_save_place_name)) }
    }
}

@Composable
private fun title(place: PlaceState, placeName: String?): String = when (place) {
    is PlaceState.Attached -> placeName ?: stringResource(R.string.moments_location_added)
    else -> stringResource(R.string.moments_add_location)
}

@Composable
private fun subtitle(place: PlaceState): String? = when (place) {
    PlaceState.Off -> null
    PlaceState.Waiting -> stringResource(R.string.moments_location_after_photo)
    PlaceState.Locating -> stringResource(R.string.moments_finding_location)
    is PlaceState.Failed -> place.message.resolve()
    is PlaceState.Attached -> buildString {
        append(stringResource(if (place.precise) R.string.moments_precise else R.string.moments_approximate))
        place.fix.accuracyMeters?.let { append(" · "); append(stringResource(R.string.moments_accuracy_meters, it.roundToInt())) }
    }
}
