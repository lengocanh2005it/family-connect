package com.familyconnect.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Brush
import com.familyconnect.app.ui.home.familymap.statusBubbleImage
import com.familyconnect.app.ui.home.familymap.statusBubbleId
import com.familyconnect.app.ui.home.familymap.BUBBLE_MARGIN_DP
import com.familyconnect.app.ui.status.DEFAULT_STATUS_EMOJI
import com.familyconnect.app.model.activeAt
import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.familyconnect.app.R
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.home.familymap.markerAgeLabel
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.LocalMemberAvatars
import com.familyconnect.app.ui.common.components.LocalMyUserId
import com.familyconnect.app.ui.common.components.loadAvatar
import com.familyconnect.app.ui.home.familymap.photoPinImage
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.home.familymap.PIN_CENTER_TO_TIP
import com.familyconnect.app.ui.home.familymap.PIN_HOLE_TO_TIP
import com.familyconnect.app.ui.home.familymap.PIN_IMAGE
import com.familyconnect.app.ui.home.familymap.PIN_IMAGE_ME
import com.familyconnect.app.ui.home.familymap.SELECTED_SCALE
import com.familyconnect.app.ui.home.familymap.SELECT_ANIMATION_MS
import com.familyconnect.app.ui.home.familymap.firstLetter
import com.familyconnect.app.ui.home.familymap.pinImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textOpacity
import org.maplibre.android.style.layers.PropertyFactory.textPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.*

private const val MAP_3D_TILT_DEGREES = 30.0
private const val MEMBER_ZOOM = 15.0
private const val ACCURACY_ALPHA = 0.06f
private const val ACCURACY_SELECTED_ALPHA = 0.12f
private const val MY_ACCURACY_ALPHA = 0.10f
private const val EARTH_RADIUS_METERS = 6_371_000.0
private const val ME_KEY = "me"

private const val PIN_SOURCE = "family-pins"
private const val ACCURACY_SOURCE = "family-accuracy"
private const val PIN_LAYER = "family-pins"
private const val SELECTED_PIN_LAYER = "family-pins-selected"
private const val ACCURACY_LAYER = "family-accuracy"
private const val PROP_KEY = "key"
private const val PROP_ICON = "icon"
private const val PROP_SELECTED = "selected"
private const val PROP_LETTER = "letter"
private const val PROP_OPACITY = "opacity"
private const val PROP_AGE = "age"
private const val PIN_AGE_LAYER = "family-pins-age"
private const val STATUS_BUBBLE_LAYER = "family-status-bubbles"
private const val PROP_BUBBLE = "bubble"
private const val BUBBLE_TIP_X = 13f
private const val BUBBLE_TIP_Y = -50f
private const val AGE_TEXT_SIZE = 11f
private const val STALE_ALPHA = 0.7f
private const val TEXT_SIZE = 18f
private const val PROP_ALPHA = "alpha"
private const val MEASURE_SOURCE = "measure-line"
private const val MEASURE_LAYER = "measure-line"
private const val MEASURE_ROUTE_LAYER = "measure-route"
private const val MEASURE_LINE_WIDTH = 3f
private const val PHOTO_PLACE_SOURCE = "photo-place"
private const val PHOTO_PLACE_LAYER = "photo-place"
private const val PHOTO_PLACE_ZOOM = 8.0
private val MEASURE_DASH = arrayOf(1.5f, 1.5f)
private val MEASURE_SIDE_PADDING = 64.dp
private val MEASURE_TOP_PADDING = 140.dp
private val MEASURE_BOTTOM_PADDING = 340.dp

@Composable
internal fun OpenStreetMap(
    vm: HomeViewModel,
    location: Location?,
    modifier: Modifier = Modifier,
    savedPlaces: List<com.familyconnect.app.api.location.SavedPlace> = emptyList(),
    onPlaceClick: (String) -> Unit = {},
    members: List<MemberPin> = emptyList(),
    selectedUserId: String? = null,
    onMemberClick: (String?) -> Unit = {},
    onMeClick: () -> Unit = {},
    onMapErrorChange: ((retry: (() -> Unit)?) -> Unit)? = null,
    myName: String? = null,
    measurePath: List<LatLng> = emptyList(),
    measureDashed: Boolean = true,
    photoPlace: LatLng? = null,
    shouldCenterPhotoPlace: Boolean = false,
    onPhotoPlaceCentered: () -> Unit = {},
) {
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val recenterRequests by vm.recenterRequests.collectAsStateWithLifecycle()
    val latestLocation = rememberUpdatedState(location)
    val latestOnPhotoPlaceCentered = rememberUpdatedState(onPhotoPlaceCentered)
    val latestOnPlaceClick = rememberUpdatedState(onPlaceClick)
    val latestOnMemberClick = rememberUpdatedState(onMemberClick)
    val latestOnMeClick = rememberUpdatedState(onMeClick)
    val latestOnMapErrorChange = rememberUpdatedState(onMapErrorChange)
    val accuracyColor = MaterialTheme.colorScheme.primary.toArgb()
    val routeColor = MaterialTheme.colorScheme.secondary.toArgb()
    val density = LocalDensity.current
    val displayedMyName = myName ?: stringResource(R.string.home_me)
    val selectedTarget = members.firstOrNull { it.userId == selectedUserId && it.showsOnMap }?.position()
    val latestSelectedTarget = rememberUpdatedState(selectedTarget)
    val hasSelectedTarget = selectedTarget != null
    val avatars = LocalMemberAvatars.current
    val myUserId = LocalMyUserId.current
    val wantedPhotos = (members.filter { it.showsOnMap }.map { it.userId } + listOfNotNull(myUserId))
        .mapNotNull { id -> avatars[id]?.let { id to it } }.toMap()
    val photos = remember { mutableStateMapOf<Pair<String, String>, Bitmap>() }
    val appContext = LocalContext.current.applicationContext
    val photoLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(wantedPhotos, photoLifecycle) {
        // Coming back to the app tries again what could not be loaded.
        photoLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            wantedPhotos.forEach { (userId, version) ->
                val key = userId to version
                if (key !in photos) launch { loadAvatar(appContext, userId, version)?.let { photos[key] = it } }
            }
        }
    }
    val shownPhotos = photos.toMap()
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var hasRendered by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<Int?>(null) }
        var meSelected by remember { mutableStateOf(false) }
        LaunchedEffect(selectedUserId) { if (selectedUserId != null) meSelected = false }
        val selectedKey = selectedUserId ?: ME_KEY.takeIf { meSelected }
        var grownKey by remember { mutableStateOf<String?>(null) }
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
                if (!hasRendered) error = R.string.map_not_loaded
            }
        }
        LaunchedEffect(error) {
            latestOnMapErrorChange.value?.invoke(if (error != null) ({ attempt++ }) else null)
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
        LaunchedEffect(map, savedPlaces) {
            val style = map?.style ?: return@LaunchedEffect
            style.getSourceAs<GeoJsonSource>("saved-radii")?.setGeoJson(FeatureCollection.fromFeatures(
                savedPlaces.map { accuracyFeature(it.lat, it.lon, it.radius.toDouble(), 0.14f) },
            ))
            style.getSourceAs<GeoJsonSource>("saved-pins")?.setGeoJson(FeatureCollection.fromFeatures(
                savedPlaces.map {
                    Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply {
                        addStringProperty(PROP_KEY, it.id)
                    }
                },
            ))
        }
        LaunchedEffect(map, photoPlace, shouldCenterPhotoPlace) {
            val currentMap = map ?: return@LaunchedEffect
            val style = currentMap.style ?: return@LaunchedEffect
            style.getSourceAs<GeoJsonSource>(PHOTO_PLACE_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(
                listOfNotNull(photoPlace?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }),
            ))
            if (photoPlace != null && shouldCenterPhotoPlace) {
                currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(currentMap.cameraPosition).target(photoPlace).zoom(PHOTO_PLACE_ZOOM).build(),
                ))
                vm.keepCamera()
                latestOnPhotoPlaceCentered.value()
            }
        }
        val now = LocalNow.current
        LaunchedEffect(map, location, members, selectedKey, displayedMyName, accuracyColor, now, avatars, myUserId, shownPhotos) {
            val currentMap = map ?: return@LaunchedEffect
            val style = currentMap.style ?: return@LaunchedEffect
            fun photoIcon(userId: String?, isMe: Boolean): String? {
                val version = avatars[userId ?: return null] ?: return null
                val photo = shownPhotos[userId to version] ?: return null
                val id = "$PIN_IMAGE:$isMe:$userId:$version"
                if (style.getImage(id) == null) style.addImage(id, photoPinImage(context, isMe, photo))
                return id
            }
            val pins = buildList {
                location?.let { fix ->
                    val photo = photoIcon(myUserId, isMe = true)
                    add(MapPin(
                        ME_KEY, Point.fromLngLat(fix.longitude, fix.latitude),
                        photo ?: PIN_IMAGE_ME, if (photo == null) firstLetter(displayedMyName) else "", 1f,
                    ))
                }
                for (pin in members) {
                    if (!pin.showsOnMap) continue
                    val target = pin.position() ?: continue
                    val status = pin.quickStatus.activeAt(now)?.takeIf { pin.userId != selectedKey }
                    val bubble = status?.let {
                        val emoji = it.emoji ?: DEFAULT_STATUS_EMOJI
                        val id = statusBubbleId(emoji, it.text, density.fontScale)
                        if (style.getImage(id) == null) style.addImage(id, statusBubbleImage(context, emoji, it.text))
                        id
                    }
                    val photo = photoIcon(pin.userId, isMe = false)
                    add(MapPin(
                        pin.userId, Point.fromLngLat(target.longitude, target.latitude),
                        photo ?: PIN_IMAGE, if (photo == null) firstLetter(pin.displayName) else "",
                        if (pin.freshness == Freshness.STALE) STALE_ALPHA else 1f,
                        pin.markerAgeLabel(now)?.resolve(context),
                        bubble,
                    ))
                }
            }
            style.getSourceAs<GeoJsonSource>(ACCURACY_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(buildList {
                for (pin in members) {
                    if (!pin.showsOnMap) continue
                    val target = pin.position() ?: continue
                    val accuracy = pin.accuracyMeters ?: continue
                    val alpha = if (pin.userId == selectedUserId) ACCURACY_SELECTED_ALPHA else ACCURACY_ALPHA
                    add(accuracyFeature(target.latitude, target.longitude, accuracy.toDouble(), alpha))
                }
                location?.let { add(accuracyFeature(it.latitude, it.longitude, it.accuracy.toDouble(), MY_ACCURACY_ALPHA)) }
            }))
            style.getLayer(ACCURACY_LAYER)?.setProperties(fillColor(accuracyColor))
            style.getSourceAs<GeoJsonSource>(PIN_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(pins.map { pin ->
                Feature.fromGeometry(pin.point).apply {
                    addStringProperty(PROP_KEY, pin.key)
                    addStringProperty(PROP_ICON, pin.icon)
                    addStringProperty(PROP_LETTER, pin.letter)
                    addNumberProperty(PROP_OPACITY, pin.opacity)
                    pin.age?.let { addStringProperty(PROP_AGE, it) }
                    pin.bubble?.let { addStringProperty(PROP_BUBBLE, it) }
                    addBooleanProperty(PROP_SELECTED, pin.key == selectedKey)
                }
            }))

            location?.let { fix ->
                if (vm.takeCenterOnFix()) {
                    currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(currentMap.cameraPosition).target(LatLng(fix.latitude, fix.longitude)).zoom(16.0)
                            .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0).build(),
                    ))
                }
            }

            val selectedLayer = style.getLayer(SELECTED_PIN_LAYER) ?: return@LaunchedEffect
            val animateGrow = selectedKey != null && selectedKey != grownKey && pins.any { it.key == selectedKey }
            grownKey = selectedKey
            if (!animateGrow) {
                selectedLayer.setProperties(iconSize(SELECTED_SCALE), textSize(TEXT_SIZE * SELECTED_SCALE))
                return@LaunchedEffect
            }
            selectedLayer.setProperties(iconSize(1f), textSize(TEXT_SIZE))
            animate(1f, SELECTED_SCALE, animationSpec = tween(SELECT_ANIMATION_MS, easing = FastOutSlowInEasing)) { value, _ ->
                selectedLayer.setProperties(iconSize(value), textSize(TEXT_SIZE * value))
            }
        }
        LaunchedEffect(map, recenterRequests) {
            if (recenterRequests == 0) return@LaunchedEffect
            val currentMap = map ?: return@LaunchedEffect
            val fix = latestLocation.value ?: return@LaunchedEffect
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(currentMap.cameraPosition)
                    .target(LatLng(fix.latitude, fix.longitude))
                    .zoom(max(currentMap.cameraPosition.zoom, MEMBER_ZOOM))
                    .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0)
                    .build(),
            ))
            vm.clearRecenterRequest()
        }
        LaunchedEffect(map, measurePath, measureDashed, routeColor) {
            val style = map?.style ?: return@LaunchedEffect
            val line = if (measurePath.size >= 2) {
                listOf(Feature.fromGeometry(LineString.fromLngLats(measurePath.map {
                    Point.fromLngLat(it.longitude, it.latitude)
                })))
            } else {
                emptyList()
            }
            style.getSourceAs<GeoJsonSource>(MEASURE_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(line))
            style.getLayer(MEASURE_LAYER)?.setProperties(
                lineColor(routeColor),
                visibility(if (measureDashed) Property.VISIBLE else Property.NONE),
            )
            style.getLayer(MEASURE_ROUTE_LAYER)?.setProperties(
                lineColor(routeColor),
                visibility(if (measureDashed) Property.NONE else Property.VISIBLE),
            )
        }
        LaunchedEffect(map, measurePath.isNotEmpty(), measureDashed) {
            val currentMap = map ?: return@LaunchedEffect
            if (measurePath.size < 2 || measurePath.all { it == measurePath.first() }) return@LaunchedEffect
            val bounds = LatLngBounds.Builder().includes(measurePath).build()
            val padding = with(density) {
                val side = MEASURE_SIDE_PADDING.roundToPx()
                intArrayOf(side, MEASURE_TOP_PADDING.roundToPx(), side, MEASURE_BOTTOM_PADDING.roundToPx())
            }
            val camera = currentMap.getCameraForLatLngBounds(
                bounds, padding, currentMap.cameraPosition.bearing, currentMap.cameraPosition.tilt,
            ) ?: return@LaunchedEffect
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(camera))
        }
        LaunchedEffect(map, selectedUserId, hasSelectedTarget, measurePath.isNotEmpty()) {
            if (measurePath.isNotEmpty()) return@LaunchedEffect
            val currentMap = map ?: return@LaunchedEffect
            val target = latestSelectedTarget.value ?: return@LaunchedEffect
            vm.keepCamera()
            val camera = CameraPosition.Builder(currentMap.cameraPosition)
                .target(target)
                .zoom(max(currentMap.cameraPosition.zoom, MEMBER_ZOOM))
                .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0)
                .build()
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(camera))
        }
        Box(modifier) {
            val errorText = error?.let { stringResource(it) }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    mapView.apply {
                        addOnDidFinishRenderingMapListener { fully ->
                            if (fully) { hasRendered = true; error = null }
                        }
                        addOnDidFailLoadingMapListener {
                            error = R.string.map_load_failed
                        }
                        getMapAsync { nativeMap ->
                            nativeMap.setPrefetchZoomDelta(0)
                            nativeMap.setMaxZoomPreference(19.0)
                            nativeMap.uiSettings.apply {
                                isLogoEnabled = false
                                isCompassEnabled = false
                                isAttributionEnabled = false
                            }
                            nativeMap.cameraPosition = vm.mapCamera ?: CameraPosition.Builder()
                                .target(LatLng(10.870166, 106.803530)).zoom(16.0)
                                .tilt(if (is3D) MAP_3D_TILT_DEGREES else 0.0).build()
                            nativeMap.addOnCameraIdleListener { vm.mapCamera = nativeMap.cameraPosition }
                            nativeMap.addOnMapClickListener { point ->
                                val screen = nativeMap.projection.toScreenLocation(point)
                                val key = nativeMap.queryRenderedFeatures(screen, SELECTED_PIN_LAYER, STATUS_BUBBLE_LAYER, PIN_LAYER)
                                    .firstOrNull()?.getStringProperty(PROP_KEY)
                                if (key == null) {
                                    val placeId = nativeMap.queryRenderedFeatures(screen, "saved-pins")
                                        .firstOrNull()?.getStringProperty(PROP_KEY)
                                    if (placeId != null) {
                                        latestOnPlaceClick.value(placeId)
                                        return@addOnMapClickListener true
                                    }
                                }
                                when (key) {
                                    null -> { meSelected = false; latestOnMemberClick.value(null) }
                                    ME_KEY -> { latestOnMemberClick.value(null); meSelected = true; latestOnMeClick.value() }
                                    else -> latestOnMemberClick.value(key)
                                }
                                true
                            }
                            val style = context.resources.openRawResource(R.raw.osm_style)
                                .bufferedReader().use { it.readText() }
                            nativeMap.setStyle(Style.Builder().fromJson(style)) { loaded ->
                                addFamilyLayers(loaded, context)
                                map = nativeMap
                            }
                        }
                    }
                },
            )
            // Keeps the clock and the battery readable over the map labels.
            val strip = MaterialTheme.colorScheme.background
            Box(
                Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(Brush.verticalGradient(0f to strip.copy(alpha = 0.9f), 0.7f to strip.copy(alpha = 0.8f), 1f to strip.copy(alpha = 0f))),
            )
            Text(
                stringResource(R.string.home_map_attribution),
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
            if ((!hasRendered || error != null) && (error == null || onMapErrorChange == null)) {
                Surface(Modifier.align(Alignment.Center).padding(24.dp), shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorText ?: stringResource(R.string.loading_map))
                        if (error != null) AppButton(text = stringResource(R.string.retry_map), onClick = { attempt++ }, style = AppButtonStyle.Text)
                        else LinearProgressIndicator(Modifier.padding(top = 8.dp).width(LoadingBarWidth))
                    }
                }
            }
        }
    }
}

/** Keeps the centred box clear of the buttons on the right of a 360dp wide screen. */
private val LoadingBarWidth = 140.dp

private class MapPin(
    val key: String,
    val point: Point,
    val icon: String,
    val letter: String,
    val opacity: Float,
    val age: String? = null,
    val bubble: String? = null,
)

private fun addFamilyLayers(style: Style, context: Context) {
    style.addImage(PIN_IMAGE, pinImage(context, false))
    style.addImage(PIN_IMAGE_ME, pinImage(context, true))
    style.addSource(GeoJsonSource(ACCURACY_SOURCE))
    style.addSource(GeoJsonSource(PIN_SOURCE))
    style.addLayer(FillLayer(ACCURACY_LAYER, ACCURACY_SOURCE).withProperties(fillOpacity(get(PROP_ALPHA))))
    style.addSource(GeoJsonSource(MEASURE_SOURCE))
    style.addLayer(
        LineLayer(MEASURE_LAYER, MEASURE_SOURCE).withProperties(
            lineWidth(MEASURE_LINE_WIDTH),
            lineDasharray(MEASURE_DASH),
            lineCap(Property.LINE_CAP_ROUND),
        ),
    )
    style.addLayer(
        LineLayer(MEASURE_ROUTE_LAYER, MEASURE_SOURCE).withProperties(
            lineWidth(MEASURE_LINE_WIDTH),
            lineJoin(Property.LINE_JOIN_ROUND),
            lineCap(Property.LINE_CAP_ROUND),
            visibility(Property.NONE),
        ),
    )
    fun pinLayer(id: String, selected: Boolean, size: Float) = SymbolLayer(id, PIN_SOURCE)
        .withProperties(
            iconImage(get(PROP_ICON)),
            iconSize(size),
            iconAnchor(Property.ICON_ANCHOR_CENTER),
            iconOffset(arrayOf(0f, -PIN_CENTER_TO_TIP)),
            iconOpacity(get(PROP_OPACITY)),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
            iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            textField(get(PROP_LETTER)),
            textFont(arrayOf("Noto Sans Bold")),
            textColor(android.graphics.Color.rgb(38, 38, 38)),
            textSize(TEXT_SIZE * size),
            textAllowOverlap(true),
            textIgnorePlacement(true),
            textAnchor(Property.TEXT_ANCHOR_CENTER),
            textPitchAlignment(Property.TEXT_PITCH_ALIGNMENT_VIEWPORT),
            textOpacity(get(PROP_OPACITY)),
            textOffset(arrayOf(0f, -PIN_HOLE_TO_TIP / TEXT_SIZE)),
        )
        .withFilter(eq(get(PROP_SELECTED), literal(selected)))
    val placeColor = android.graphics.Color.rgb(0, 137, 123)
    style.addSource(GeoJsonSource("saved-radii"))
    style.addLayer(
        FillLayer("saved-radii", "saved-radii").withProperties(
            fillColor(placeColor), fillOpacity(0.14f),
            org.maplibre.android.style.layers.PropertyFactory.fillOutlineColor(placeColor),
        ),
    )
    style.addSource(GeoJsonSource("saved-pins"))
    style.addLayer(
        CircleLayer("saved-pins", "saved-pins").withProperties(
            circleRadius(10f), circleColor(placeColor),
            circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(3f),
        ),
    )
    style.addSource(GeoJsonSource(PHOTO_PLACE_SOURCE))
    style.addLayer(
        CircleLayer(PHOTO_PLACE_LAYER, PHOTO_PLACE_SOURCE).withProperties(
            circleRadius(9f),
            circleColor(android.graphics.Color.rgb(229, 57, 53)),
            circleStrokeColor(android.graphics.Color.WHITE),
            circleStrokeWidth(3f),
        ),
    )
    style.addLayer(
        SymbolLayer(PIN_AGE_LAYER, PIN_SOURCE).withProperties(
            textField(get(PROP_AGE)),
            textFont(arrayOf("Noto Sans Bold")),
            textSize(AGE_TEXT_SIZE),
            textColor(android.graphics.Color.rgb(38, 38, 38)),
            textHaloColor(android.graphics.Color.WHITE),
            textHaloWidth(2f),
            textAnchor(Property.TEXT_ANCHOR_TOP),
            textOffset(arrayOf(0f, 0.3f)),
            textAllowOverlap(true),
            textIgnorePlacement(true),
            textPitchAlignment(Property.TEXT_PITCH_ALIGNMENT_VIEWPORT),
        ).withFilter(has(PROP_AGE)),
    )
    style.addLayer(pinLayer(PIN_LAYER, selected = false, size = 1f))
    style.addLayer(
        SymbolLayer(STATUS_BUBBLE_LAYER, PIN_SOURCE).withProperties(
            iconImage(get(PROP_BUBBLE)),
            iconAnchor(Property.ICON_ANCHOR_BOTTOM_LEFT),
            iconOffset(arrayOf(BUBBLE_TIP_X - BUBBLE_MARGIN_DP, BUBBLE_TIP_Y + BUBBLE_MARGIN_DP)),
            iconOpacity(get(PROP_OPACITY)),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
            iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
        ).withFilter(has(PROP_BUBBLE)),
    )
    style.addLayer(pinLayer(SELECTED_PIN_LAYER, selected = true, size = SELECTED_SCALE))
}

private fun accuracyFeature(latitude: Double, longitude: Double, meters: Double, alpha: Float): Feature {
    val ring = accuracyBoundary(latitude, longitude, meters).map { Point.fromLngLat(it.longitude, it.latitude) }
    return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply { addNumberProperty(PROP_ALPHA, alpha) }
}

private fun MemberPin.position(): LatLng? = latitude?.let { lat -> longitude?.let { lon -> LatLng(lat, lon) } }

private fun accuracyBoundary(latitudeDegrees: Double, longitudeDegrees: Double, meters: Double): List<LatLng> {
    val latitude = Math.toRadians(latitudeDegrees)
    val longitude = Math.toRadians(longitudeDegrees)
    val distance = meters.coerceAtLeast(0.0) / EARTH_RADIUS_METERS
    return (0..64).map { index ->
        val bearing = 2 * PI * index / 64
        val lat = asin(sin(latitude) * cos(distance) + cos(latitude) * sin(distance) * cos(bearing))
        val lon = longitude + atan2(sin(bearing) * sin(distance) * cos(latitude), cos(distance) - sin(latitude) * sin(lat))
        LatLng(Math.toDegrees(lat), Math.toDegrees(lon))
    }
}
