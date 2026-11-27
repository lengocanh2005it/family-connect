package com.familyconnect.app.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppChoiceChip
import com.familyconnect.app.common.components.AppAvatar
import com.familyconnect.app.common.components.AppIconButton
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.LocalAppToastState
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.model.AppButtonSize
import com.familyconnect.app.model.AppButtonStyle
import com.familyconnect.app.model.AppToastType

@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    place: String?,
    onSettings: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onCamera: () -> Unit,
) {
    val context = LocalContext.current
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    val isLocating = locationStatus == "Getting location…"
    if (isLocating) {
        DisposableEffect(toast) {
            toast.show("Getting location…", type = AppToastType.Loading)
            val loadingToast = toast.currentToast
            onDispose { toast.dismiss(loadingToast) }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) vm.getCurrentLocation(grants[Manifest.permission.ACCESS_FINE_LOCATION] == true)
        else {
            vm.setLocationStatus(null)
            toast.show("Location permission is not granted. You can still use the map.", type = AppToastType.Warning)
        }
    }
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
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(start = 0.dp, top = 0.dp, end = AppSpacing.regular, bottom = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                Surface(Modifier.weight(1f), shape = RoundedCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomEnd = 8.dp, bottomStart = 0.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Row(Modifier.padding(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        AppAvatar("Lorem ipsum 08", Modifier.size(44.dp))
                        Column(Modifier.padding(start = 12.dp, end = 8.dp)) {
                            Text("connect", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                AppIconButton(onClick = onSettings, style = AppButtonStyle.Elevated) {
                    Icon(Lucide.Settings, "Settings", modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.height(AppSpacing.small))
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = AppShapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    AppButton(text = "Get location", style = AppButtonStyle.Text, onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) vm.getCurrentLocation(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    })
                }
                AppChoiceChip(text = "3D", selected = is3D, onClick = vm::toggle3D)
                location?.let { Surface(shape = AppShapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLowest) { Text("±${it.accuracy.toInt()} m", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium) } }
            }
            locationStatus?.takeUnless { isLocating }?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest, AppShapes.card).padding(8.dp)) }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, "Feed", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, "Messages", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, "Create post", Modifier.size(28.dp)) }
                }
            }
        }
    }
}
