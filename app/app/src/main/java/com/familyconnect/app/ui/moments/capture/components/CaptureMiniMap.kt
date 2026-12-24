package com.familyconnect.app.ui.moments.capture.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.R
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.ui.common.theme.AppShapes
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private const val MINI_MAP_ZOOM = 15.5

@Composable
internal fun CaptureMiniMap(fix: LocationFix, modifier: Modifier = Modifier, showStaticPin: Boolean = false) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var metersPerPx by remember { mutableFloatStateOf(0f) }
    val mapView = remember(context) {
        MapView(context, MapLibreMapOptions.createFromAttributes(context, null).textureMode(true)).apply { onCreate(null) }
    }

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
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(map, fix) {
        val current = map ?: return@LaunchedEffect
        current.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(fix.latitude, fix.longitude), MINI_MAP_ZOOM))
        metersPerPx = current.projection.getMetersPerPixelAtLatitude(fix.latitude).toFloat()
    }

    Box(modifier.clip(AppShapes.small).background(MaterialTheme.colorScheme.surfaceContainer)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    addOnDidFinishRenderingMapListener { fully -> if (fully) loaded = true }
                    addOnDidFailLoadingMapListener { failed = true }
                    getMapAsync { nativeMap ->
                        nativeMap.uiSettings.apply {
                            setAllGesturesEnabled(false)
                            isLogoEnabled = false
                            isCompassEnabled = false
                            isAttributionEnabled = false
                        }
                        nativeMap.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(fix.latitude, fix.longitude)).zoom(MINI_MAP_ZOOM).build()
                        val style = context.resources.openRawResource(R.raw.osm_style).bufferedReader().use { it.readText() }
                        nativeMap.setStyle(Style.Builder().fromJson(style)) { map = nativeMap }
                    }
                }
            },
        )
        fix.accuracyMeters?.takeIf { metersPerPx > 0f }?.let { accuracy ->
            val diameter = with(density) { (accuracy / metersPerPx * 2f).toDp() }.coerceIn(24.dp, 96.dp)
            Box(
                Modifier.align(Alignment.Center).size(diameter)
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = .18f), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = .48f), CircleShape),
            )
        }
        if (showStaticPin) Icon(Lucide.MapPin, stringResource(R.string.moments_snapshot_location), Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.primary)
        else LocationDot(Modifier.align(Alignment.Center))
        Text(
            "© OpenStreetMap",
            Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF303030).copy(alpha = .72f),
        )
        AnimatedVisibility(visible = !loaded, exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (failed) R.string.moments_map_unavailable else R.string.moments_map_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LocationDot(modifier: Modifier) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_800, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse-progress",
    )
    val accent = MaterialTheme.colorScheme.primary
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(20.dp).scale(1f + progress * 1.4f)
                .graphicsLayer { alpha = (1f - progress) * .5f }
                .background(accent, CircleShape),
        )
        Box(
            Modifier.size(18.dp).background(Color.White, CircleShape).padding(3.dp)
                .background(accent, CircleShape),
        )
    }
}
