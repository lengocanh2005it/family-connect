@file:Suppress("DEPRECATION")

package com.familyconnect.app.ui.home

import android.graphics.Color
import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolygonOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.FillExtrusionLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.*

private const val MAP_3D_TILT_DEGREES = 30.0

@Composable
internal fun OpenStreetMap(vm: HomeViewModel, location: Location?, modifier: Modifier = Modifier) {
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var hasRendered by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val mapView = remember(context) { MapView(context).apply { tag = "home-map"; onCreate(null) } }
        DisposableEffect(mapView, lifecycle) {
            var started = false
            var resumed = false
            fun sync() {
                val shouldStart = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                val shouldResume = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (resumed && !shouldResume) { mapView.onPause(); resumed = false }
                if (started && !shouldStart) { mapView.onStop(); started = false }
                if (!started && shouldStart) { mapView.onStart(); started = true }
                if (!resumed && shouldResume) { mapView.onResume(); resumed = true }
            }
            val observer = LifecycleEventObserver { _, _ ->
                sync()
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.cancelLocationRequest()
            }
            lifecycle.addObserver(observer)
            sync()
            onDispose {
                lifecycle.removeObserver(observer)
                vm.cancelLocationRequest()
                if (resumed) mapView.onPause()
                if (started) mapView.onStop()
                mapView.onDestroy()
            }
        }
        LaunchedEffect(hasRendered) {
            if (!hasRendered) {
                delay(15_000)
                if (!hasRendered) error = "The map has not loaded. Check your connection and try again."
            }
        }
        LaunchedEffect(map, is3D) {
            val currentMap = map ?: return@LaunchedEffect
            currentMap.style?.getLayerAs<FillExtrusionLayer>("buildings-3d")?.setProperties(
                visibility(if (is3D) Property.VISIBLE else Property.NONE),
            )
            val camera = CameraPosition.Builder(currentMap.cameraPosition)
                .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0).build()
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(camera))
        }
        LaunchedEffect(map, location) {
            val currentMap = map ?: return@LaunchedEffect
            currentMap.clear()
            location?.let { fix ->
                val point = LatLng(fix.latitude, fix.longitude)
                currentMap.addPolygon(PolygonOptions().addAll(accuracyBoundary(fix))
                    .fillColor(Color.rgb(33, 150, 243)).alpha(0.2f))
                currentMap.addMarker(MarkerOptions().position(point).title("Your location"))
                if (vm.centeredLocationTime != fix.elapsedRealtimeNanos) {
                    vm.centeredLocationTime = fix.elapsedRealtimeNanos
                    currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(currentMap.cameraPosition).target(point).zoom(16.0)
                            .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0).build(),
                    ))
                }
            }
        }
        Box(modifier) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    mapView.apply {
                        addOnDidFinishRenderingMapListener { fully ->
                            if (fully) { hasRendered = true; error = null }
                        }
                        addOnDidFailLoadingMapListener {
                            error = "Unable to load the map. Check your connection and try again."
                        }
                        getMapAsync { nativeMap ->
                            nativeMap.setPrefetchZoomDelta(0)
                            nativeMap.setMaxZoomPreference(19.0)
                            nativeMap.uiSettings.apply {
                                isLogoEnabled = false
                                isCompassEnabled = false
                                setAttributionMargins(8, 0, 0, 8)
                            }
                            nativeMap.cameraPosition = vm.mapCamera ?: CameraPosition.Builder()
                                .target(LatLng(10.7769, 106.7009)).zoom(16.0)
                                .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0).build()
                            nativeMap.addOnCameraIdleListener { vm.mapCamera = nativeMap.cameraPosition }
                            val style = context.resources.openRawResource(R.raw.osm_style)
                                .bufferedReader().use { it.readText() }
                            nativeMap.setStyle(Style.Builder().fromJson(style)) { map = nativeMap }
                        }
                    }
                },
            )
            Text(
                "© OpenMapTiles · © OpenStreetMap contributors",
                modifier = Modifier.align(Alignment.BottomStart).safeDrawingPadding()
                    .padding(start = 8.dp, bottom = 4.dp)
                    .clickable {
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://openfreemap.org/#attribution"))
                            .let { context.startActivity(it) }
                    },
                color = androidx.compose.ui.graphics.Color(0xFF303030),
                style = MaterialTheme.typography.labelSmall.copy(
                    shadow = Shadow(color = androidx.compose.ui.graphics.Color.White, blurRadius = 3f),
                ),
            )
            if (!hasRendered || error != null) {
                Surface(Modifier.align(Alignment.Center).padding(24.dp), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error ?: "Loading map…")
                        if (error != null) AppButton(text = "Retry map", onClick = { attempt++ }, style = AppButtonStyle.Text)
                        else LinearProgressIndicator(Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

private fun accuracyBoundary(fix: Location): List<LatLng> {
    val latitude = Math.toRadians(fix.latitude)
    val longitude = Math.toRadians(fix.longitude)
    val distance = fix.accuracy.coerceAtLeast(0f) / 6_371_000.0
    return (0..64).map { index ->
        val bearing = 2 * PI * index / 64
        val lat = asin(sin(latitude) * cos(distance) + cos(latitude) * sin(distance) * cos(bearing))
        val lon = longitude + atan2(sin(bearing) * sin(distance) * cos(latitude), cos(distance) - sin(latitude) * sin(lat))
        LatLng(Math.toDegrees(lat), Math.toDegrees(lon))
    }
}
