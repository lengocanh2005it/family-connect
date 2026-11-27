package com.familyconnect.app.home

<<<<<<< Updated upstream
=======
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
>>>>>>> Stashed changes
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
<<<<<<< Updated upstream
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppAvatar
=======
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
>>>>>>> Stashed changes
import com.familyconnect.app.common.components.AppIconButton
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.home.components.MapIllustration
import com.familyconnect.app.home.components.MapPin
import com.familyconnect.app.model.AppButtonSize
import com.familyconnect.app.model.AppButtonStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    place: String?,
    onSettings: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onCamera: () -> Unit,
) {
<<<<<<< Updated upstream
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val mapWidth = maxWidth
        val mapHeight = maxHeight
        MapIllustration()
        val positions = listOf(.16f to .34f, .65f to .43f, .22f to .58f, .66f to .56f)
        vm.visibleMembers.forEach { member ->
            val index = vm.mapMembers.indexOf(member)
            val (x, y) = positions[index % positions.size]
            MapPin(member, Modifier.offset(x = mapWidth * x, y = mapHeight * y))
        }
=======
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
    val isLocating = locationStatus == "Getting location…"
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        OpenStreetMap(vm, location, Modifier.fillMaxSize())
>>>>>>> Stashed changes
        if (place != null) {
            Surface(Modifier.align(Alignment.Center), shape = AppShapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Row(Modifier.padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Icon(Lucide.MapPin, null)
                    Text(place, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
<<<<<<< Updated upstream
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(AppSpacing.regular)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                Surface(Modifier.weight(1f), shape = AppShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp) {
                    Row(Modifier.padding(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        AppAvatar("Lorem ipsum 08", Modifier.size(44.dp))
                        Column(Modifier.padding(start = 12.dp, end = 8.dp)) {
                            Text("connect", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                AppIconButton(onClick = onSettings, style = AppButtonStyle.Elevated) {
                    Icon(Lucide.Settings, "Cài đặt")
                }
            }
=======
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
                LocationChip(vm, accuracyMeters = location?.accuracy?.toInt(), modifier = Modifier.weight(1f, fill = false))
                AppIconButton(onClick = onSettings, modifier = Modifier.padding(start = AppSpacing.medium), style = AppButtonStyle.Elevated) {
                    Icon(Lucide.Settings, "Settings", modifier = Modifier.size(24.dp))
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
>>>>>>> Stashed changes
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                MapModeToggle(is3D = is3D, onToggle = vm::toggle3D, modifier = Modifier.padding(bottom = 8.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, "Bản tin", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, "Tin nhắn", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, "Đăng bài viết", Modifier.size(28.dp)) }
                }
            }
        }
    }
}

/** One quiet pill: the location action, plus the fix accuracy once there is one. */
@Composable
private fun LocationChip(vm: HomeViewModel, accuracyMeters: Int?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(48.dp),
        shape = AppShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LocationPermissionButton(vm, modifier = Modifier.fillMaxHeight())
            AnimatedVisibility(
                visible = accuracyMeters != null,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                val meters = accuracyMeters ?: 0
                Row(
                    modifier = Modifier
                        .padding(end = 16.dp)
                        .clearAndSetSemantics { contentDescription = "Location accuracy: plus or minus $meters meters" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .padding(end = 10.dp)
                            .size(width = 1.dp, height = 16.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                    Text(
                        text = "±$meters m",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Bottom-left map mode switch; shows the current mode, tapping flips it. */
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
