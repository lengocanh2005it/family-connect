package com.familyconnect.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.home.share.ShareLocationButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    place: String?,
    onSettings: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onCamera: () -> Unit,
    onShareLocation: () -> Unit,
) {
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
    val isLocationEnabled by vm.isLocationEnabled.collectAsStateWithLifecycle()
    val isLocating = locationStatus == "Getting location…"
    val canShare = isLocationEnabled && location != null
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        OpenStreetMap(vm, location, Modifier.fillMaxSize())
        if (place != null) {
            Surface(Modifier.align(Alignment.Center), shape = AppShapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Row(Modifier.padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Icon(Lucide.MapPin, null)
                    Text(place, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular, bottom = 40.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LocationChip(vm, modifier = Modifier.weight(1f, fill = false))
                    ShareLocationButton(
                        visible = canShare,
                        onClick = onShareLocation,
                        modifier = Modifier.padding(start = AppSpacing.small),
                    )
                }
                AppIconButton(onClick = onSettings, modifier = Modifier.padding(start = AppSpacing.medium), style = AppButtonStyle.Elevated) {
                    Icon(Lucide.Settings, "Settings", modifier = Modifier.size(24.dp))
                }
            }
            val accuracyMeters = location?.accuracy?.toInt()
            AnimatedVisibility(
                visible = accuracyMeters != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                val meters = accuracyMeters ?: 0
                Surface(
                    modifier = Modifier.padding(top = AppSpacing.small),
                    shape = AppShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text(
                        text = "±$meters m",
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .clearAndSetSemantics { contentDescription = "Location accuracy: plus or minus $meters meters" },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            locationStatus?.takeUnless { isLocating }?.let {
                Surface(
                    modifier = Modifier.padding(top = AppSpacing.small).widthIn(max = 280.dp),
                    shape = AppShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Lucide.LocateOff, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(text = it, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                MapModeToggle(is3D = is3D, onToggle = vm::toggle3D, modifier = Modifier.padding(bottom = 8.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, "Feed", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, "Messages", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, "Create post", Modifier.size(28.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LocationChip(vm: HomeViewModel, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(48.dp),
        shape = AppShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        LocationPermissionButton(vm, modifier = Modifier.fillMaxHeight())
    }
}

@Composable
private fun MapModeToggle(is3D: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val mode = if (is3D) "3D" else "2D"
    AppIconButton(
        onClick = onToggle,
        modifier = modifier.semantics {
            selected = is3D
            contentDescription = "Map view $mode. Switch to ${if (is3D) "2D" else "3D"}"
        },
        style = AppButtonStyle.Elevated,
    ) {
        AnimatedContent(targetState = mode, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "mapMode") {
            Text(
                it,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.wrapContentSize(unbounded = true),
            )
        }
    }
}
