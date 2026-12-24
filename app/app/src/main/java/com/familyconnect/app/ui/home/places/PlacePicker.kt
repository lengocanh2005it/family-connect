package com.familyconnect.app.ui.home.places

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

@Composable
internal fun PlacePicker(initial: LatLng?, onPicked: (LatLng) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.places_map_instruction),
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                var map by remember { mutableStateOf<MapLibreMap?>(null) }
                var failed by remember { mutableStateOf(false) }
                val context = LocalContext.current
                val resources = LocalResources.current
                val links = LocalUriHandler.current
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                val view = remember(context) {
                    MapView(context, MapLibreMapOptions.createFromAttributes(context, null).textureMode(true))
                        .apply { onCreate(null) }
                }
                DisposableEffect(view, lifecycle) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> view.onStart()
                            Lifecycle.Event.ON_RESUME -> view.onResume()
                            Lifecycle.Event.ON_PAUSE -> view.onPause()
                            Lifecycle.Event.ON_STOP -> view.onStop()
                            else -> Unit
                        }
                    }
                    lifecycle.addObserver(observer)
                    onDispose {
                        lifecycle.removeObserver(observer)
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
                        view.onDestroy()
                    }
                }
                Box(Modifier.fillMaxWidth().height(300.dp).clip(AppShapes.small)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            view.apply {
                                addOnDidFailLoadingMapListener { failed = true }
                                getMapAsync { nativeMap ->
                                    nativeMap.uiSettings.apply {
                                        isTiltGesturesEnabled = false
                                        isLogoEnabled = false
                                        isAttributionEnabled = false
                                    }
                                    nativeMap.moveCamera(CameraUpdateFactory.newLatLngZoom(initial ?: LatLng(10.7769, 106.7009), 14.0))
                                    nativeMap.addOnMapClickListener { point ->
                                        nativeMap.moveCamera(CameraUpdateFactory.newLatLng(point))
                                        true
                                    }
                                    val style = resources.openRawResource(R.raw.osm_style)
                                        .bufferedReader().use { it.readText() }
                                    nativeMap.setStyle(Style.Builder().fromJson(style)) { map = nativeMap }
                                }
                            }
                        },
                    )
                    Icon(Lucide.MapPin, stringResource(R.string.places_selected_point), Modifier.align(Alignment.Center).offset(y = (-18).dp).size(36.dp), tint = MaterialTheme.colorScheme.error)
                    Text(
                        stringResource(R.string.places_map_attribution),
                        Modifier.align(Alignment.BottomCenter)
                            .clickable { links.openUri("https://openfreemap.org/#attribution") }
                            .padding(4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (failed) Text(stringResource(R.string.places_map_unavailable), color = MaterialTheme.colorScheme.error)
                AppButton(stringResource(R.string.places_use_point), modifier = Modifier.fillMaxWidth(), size = AppButtonSize.Large, enabled = map != null && !failed, onClick = {
                    map?.cameraPosition?.target?.wrap()?.let(onPicked)
                })
                AppButton(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.fillMaxWidth(), style = AppButtonStyle.Text)
            }
        }
    }
}
