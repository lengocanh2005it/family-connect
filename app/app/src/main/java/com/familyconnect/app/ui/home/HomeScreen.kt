package com.familyconnect.app.ui.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

import com.familyconnect.app.ui.common.components.OfflineBanner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.PublishErrorKind
import com.familyconnect.app.core.location.warningTextResId
import com.familyconnect.app.core.location.stopErrorTextResId
import com.familyconnect.app.R
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.common.formatting.rememberTickingNow
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.familymap.FamilyButton
import com.familyconnect.app.ui.home.familymap.FamilyMapUiState
import com.familyconnect.app.ui.home.familymap.FamilyMapViewModel
import com.familyconnect.app.ui.home.familymap.FamilyMembersSheet
import com.familyconnect.app.ui.status.MyStatusButton
import com.familyconnect.app.ui.status.MyStatusSheet
import com.familyconnect.app.ui.status.MyStatusUiState
import com.familyconnect.app.ui.status.MyStatusViewModel
import com.familyconnect.app.ui.home.familymap.MapFallbackPanel
import com.familyconnect.app.ui.home.familymap.MemberCard
import com.familyconnect.app.ui.home.familymap.MemberRouteUiState
import com.familyconnect.app.ui.home.familymap.MemberRouteViewModel
import com.familyconnect.app.ui.home.share.PILL_BACKGROUND_HINT
import com.familyconnect.app.ui.home.share.PILL_FOREGROUND_HINT
import com.familyconnect.app.ui.home.share.ShareLocationButton
import com.familyconnect.app.ui.home.share.SharingAudience
import com.familyconnect.app.ui.home.share.SharingNowPill
import org.maplibre.android.geometry.LatLng
import com.familyconnect.app.model.MomentPlace

@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    familyVm: FamilyMapViewModel,
    routeVm: MemberRouteViewModel,
    statusVm: MyStatusViewModel,
    place: MomentPlace?,
    shouldCenterPlace: Boolean,
    onPlaceCentered: () -> Unit,
    onSettings: () -> Unit,
    inboxUnread: Int,
    onInbox: () -> Unit,
    onManageFamilies: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onAlbums: () -> Unit,
    onCamera: () -> Unit,
    onShareLocation: () -> Unit,
    onShareRecipients: () -> Unit,
    onHelp: () -> Unit,
) {
    val context = LocalContext.current
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
    val isLocationEnabled by vm.isLocationEnabled.collectAsStateWithLifecycle()
    val isLocating = locationStatus == UiText(R.string.location_getting)
    val canShare = isLocationEnabled && location != null
    val sharingState by vm.sharingState.collectAsStateWithLifecycle()
    val isSharing = sharingState is LocationSharingState.Active || sharingState is LocationSharingState.Stopping
    val isShareBusy = sharingState is LocationSharingState.Starting || sharingState is LocationSharingState.Stopping
    val shareMessage by vm.shareMessage.collectAsStateWithLifecycle()
    val shareMessageText = shareMessage?.resolve()
    val toast = LocalAppToastState.current
    LaunchedEffect(shareMessageText) {
        shareMessageText?.let {
            toast.show(it)
            vm.clearShareMessage()
        }
    }
    val activeShare = sharingState as? LocationSharingState.Active
    val backgroundShareId by vm.backgroundShareId.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.retryPendingStopIfNeeded()
        statusVm.load(refresh = true)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(familyVm, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.refreshPlaces()
            familyVm.refreshWhileVisible()
        }
    }
    val familyState by familyVm.state.collectAsStateWithLifecycle()
    val selectedUserId by familyVm.selectedUserId.collectAsStateWithLifecycle()
    LaunchedEffect(place, shouldCenterPlace) {
        if (shouldCenterPlace && place?.hasCoordinates == true) familyVm.select(null)
    }
    val routeState by routeVm.state.collectAsStateWithLifecycle()
    val now = rememberTickingNow()
    val members = (familyState as? FamilyMapUiState.Content)?.members.orEmpty().map { it.at(now) }
    val selectedMember = members.firstOrNull { it.userId == selectedUserId }
    val liveCount = members.count { it.freshness == Freshness.FRESH }
    val audience = activeShare?.let { share ->
        val names = members.associate { it.userId to it.displayName }
        SharingAudience(
            everyone = share.visibleToEveryone,
            names = share.recipientIds.mapNotNull { names[it] },
            recipientCount = share.recipientIds.size,
            known = share.visibilityMode != null && !share.recipientsUncertain,
        )
    }
    var showFamily by rememberSaveable { mutableStateOf(false) }
    var showStatus by rememberSaveable { mutableStateOf(false) }
    val statusState by statusVm.state.collectAsStateWithLifecycle()
    var mapRetry by remember { mutableStateOf<(() -> Unit)?>(null) }
    var measuringUserId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedUserId) { if (selectedUserId != measuringUserId) measuringUserId = null }
    val myFix = location?.takeIf { isLocationEnabled }
    val placesState by vm.savedPlaces.collectAsStateWithLifecycle()
    val savedPlaces = placesState.places
    var selectedPlaceId by remember { mutableStateOf<String?>(null) }
    savedPlaces.firstOrNull { it.id == selectedPlaceId }?.let {
        PlaceDetails(it, myFix) { selectedPlaceId = null }
    }
    val measureTarget = selectedMember
        ?.takeIf { it.userId == measuringUserId && it.showsOnMap && myFix != null }
        ?.let { member -> member.latitude?.let { lat -> member.longitude?.let { lon -> LatLng(lat, lon) } } }
    LaunchedEffect(measuringUserId, myFix?.latitude, myFix?.longitude, measureTarget) {
        if (myFix != null && measureTarget != null) {
            routeVm.update(
                measuringUserId!!,
                GeoPoint(myFix.latitude, myFix.longitude),
                GeoPoint(measureTarget.latitude, measureTarget.longitude),
            )
        } else {
            routeVm.clear()
        }
    }
    val isMeasuring = measureTarget != null
    val measurePath = if (myFix != null && measureTarget != null) {
        when (val route = routeState) {
            is MemberRouteUiState.Ready -> route.route.points.map { LatLng(it.latitude, it.longitude) }
            is MemberRouteUiState.Loading, is MemberRouteUiState.Unavailable ->
                listOf(LatLng(myFix.latitude, myFix.longitude), measureTarget)
            MemberRouteUiState.Idle -> emptyList()
        }
    } else emptyList()

    CompositionLocalProvider(LocalNow provides now) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
            OpenStreetMap(
                vm = vm,
                location = location,
                modifier = Modifier.fillMaxSize(),
                savedPlaces = savedPlaces,
                onPlaceClick = { selectedPlaceId = it },
                members = members,
                selectedUserId = selectedUserId,
                onMemberClick = { if (it != null || !isMeasuring) familyVm.select(it) },
                onMeClick = { if (!isMeasuring) showStatus = true },
                measurePath = measurePath,
                measureDashed = routeState !is MemberRouteUiState.Ready,
                onMapErrorChange = { mapRetry = it },
                photoPlace = place?.let { p -> p.lat?.let { lat -> p.lon?.let { lon -> LatLng(lat, lon) } } },
                shouldCenterPhotoPlace = shouldCenterPlace && selectedUserId == null && measurePath.isEmpty(),
                onPhotoPlaceCentered = onPlaceCentered,
            )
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
                            visible = canShare || isSharing || isShareBusy,
                            onClick = { if (isSharing) vm.stopSharing() else onShareLocation() },
                            modifier = Modifier.padding(start = AppSpacing.small),
                            isSharing = isSharing,
                            isBusy = isShareBusy,
                        )
                    }
                    AppIconButton(onClick = onSettings, modifier = Modifier.padding(start = AppSpacing.medium), style = AppButtonStyle.Elevated) {
                        Icon(Lucide.Settings, stringResource(R.string.home_settings), modifier = Modifier.size(24.dp))
                    }
                }
                OfflineBanner(Modifier.padding(top = AppSpacing.small))
                val accuracyMeters = location?.takeIf { it.hasAccuracy() }?.accuracy?.toInt()
                val showsSharingPill = activeShare != null && !activeShare.stopPending && audience != null
                AnimatedVisibility(
                    visible = showsSharingPill,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    if (activeShare != null && audience != null) {
                        SharingNowPill(
                            audience = audience,
                            expiresAt = activeShare.expiresAt,
                            accuracyMeters = accuracyMeters,
                            onClick = onShareRecipients,
                            modifier = Modifier.padding(top = AppSpacing.small),
                            updatesHint = if (backgroundShareId == activeShare.shareId) PILL_BACKGROUND_HINT else PILL_FOREGROUND_HINT,
                        )
                    }
                }
                when (placesState) {
                    MapPlacesState.Loading -> Surface(
                        modifier = Modifier.padding(top = AppSpacing.small),
                        shape = AppShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Text(
                            stringResource(R.string.places_loading),
                            modifier = Modifier.padding(AppSpacing.small),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    is MapPlacesState.Failure -> SharingStatusNotice(
                        message = stringResource(R.string.places_error_load),
                        onRetry = vm::refreshPlaces,
                    )
                    is MapPlacesState.Content -> Unit
                }
                when {
                    sharingState is LocationSharingState.RestoreFailed -> SharingStatusNotice(
                        message = stringResource(R.string.share_status_unavailable),
                        onRetry = vm::retryRestoreShare,
                    )
                    activeShare?.stopPending == true -> SharingStatusNotice(
                        message = stringResource(activeShare.stopErrorTextResId() ?: R.string.warning_stop_sharing),
                        onRetry = null,
                    )
                    activeShare?.publishError != null -> SharingStatusNotice(
                        message = stringResource(activeShare.warningTextResId() ?: R.string.warning_validation),
                        onRetry = if (activeShare.publishError == PublishErrorKind.Uncertain && activeShare.pendingSample != null) {
                            {
                                fun granted(permission: String) =
                                    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                                val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                                vm.retryPendingSample(
                                    hasPermission = precise || granted(Manifest.permission.ACCESS_COARSE_LOCATION),
                                    precise = precise,
                                )
                            }
                        } else null,
                    )
                }
                AnimatedVisibility(
                    visible = accuracyMeters != null && !showsSharingPill,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    val meters = accuracyMeters ?: 0
                    val accuracyDescription = stringResource(R.string.share_accuracy_home_accessibility, meters)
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
                                .clearAndSetSemantics { contentDescription = accuracyDescription },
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
                            Text(text = it.resolve(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                val retry = mapRetry
                if (retry != null) {
                    MapFallbackPanel(
                        state = familyState,
                        selectedUserId = selectedUserId,
                        onSelect = familyVm::select,
                        onRetryMap = retry,
                        onRetryLoad = familyVm::load,
                        modifier = Modifier.weight(1f, fill = false).padding(top = AppSpacing.small),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                AnimatedContent(
                    targetState = selectedMember,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        (fadeIn() + slideInVertically { it / 3 }) togetherWith (fadeOut() + slideOutVertically { it / 3 })
                    },
                    contentAlignment = Alignment.BottomCenter,
                    contentKey = { it?.userId },
                    label = "memberCard",
                ) { member ->
                    if (member == null) {
                        MapActions(
                            is3D = is3D,
                            onToggle3D = vm::toggle3D,
                            canRecenter = location != null,
                            onRecenter = vm::recenterOnMe,
                            liveCount = liveCount,
                            onFamily = { showFamily = true },
                            onFeed = onFeed,
                            onMessages = onMessages,
                            onCamera = onCamera,
                            inboxUnread = inboxUnread,
                            onInbox = onInbox,
                            onAlbums = onAlbums,
                            onHelp = onHelp,
                            statusButton = {
                                if (statusState != MyStatusUiState.NoFamily) {
                                    MyStatusButton(
                                        status = (statusState as? MyStatusUiState.Ready)?.status,
                                        onClick = { showStatus = true },
                                    )
                                }
                            },
                        )
                    } else {
                        MemberCard(
                            pin = member,
                            canMeasure = myFix != null && member.showsOnMap,
                            measuring = measuringUserId == member.userId && measureTarget != null,
                            route = routeState,
                            onToggleMeasure = {
                                measuringUserId = if (measuringUserId == member.userId) null else member.userId
                            },
                            onClose = {
                                measuringUserId = null
                                familyVm.select(null)
                            },
                        )
                    }
                }
            }
            if (showFamily) {
                FamilyMembersSheet(
                    state = familyState,
                    selectedUserId = selectedUserId,
                    onSelect = {
                        familyVm.select(it)
                        showFamily = false
                    },
                    onRetry = familyVm::load,
                    onManage = {
                        showFamily = false
                        onManageFamilies()
                    },
                    onDismiss = { showFamily = false },
                )
            }
            if (showStatus) {
                LaunchedEffect(Unit) { statusVm.load(refresh = true) }
                MyStatusSheet(
                    state = statusState,
                    onEdit = statusVm::edit,
                    onCancel = statusVm::cancelEdit,
                    onSave = statusVm::set,
                    onClear = statusVm::clear,
                    onRetry = { statusVm.load(refresh = true) },
                    onDismiss = {
                        statusVm.cancelEdit()
                        showStatus = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun SharingStatusNotice(message: String, onRetry: (() -> Unit)?) {
    Surface(
        modifier = Modifier.padding(top = AppSpacing.small),
        shape = AppShapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(
                start = AppSpacing.regular,
                end = if (onRetry == null) AppSpacing.regular else AppSpacing.small,
                top = if (onRetry == null) AppSpacing.small else 0.dp,
                bottom = if (onRetry == null) AppSpacing.small else 0.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (onRetry != null) {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.home_retry)) }
            }
        }
    }
}

@Composable
private fun MapActions(
    is3D: Boolean,
    onToggle3D: () -> Unit,
    canRecenter: Boolean,
    onRecenter: () -> Unit,
    liveCount: Int,
    onFamily: () -> Unit,
    onFeed: () -> Unit,
    onMessages: () -> Unit,
    onCamera: () -> Unit,
    inboxUnread: Int,
    onInbox: () -> Unit,
    onAlbums: () -> Unit,
    onHelp: () -> Unit,
    statusButton: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(
            modifier = Modifier.padding(bottom = AppSpacing.small),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            AppIconButton(onClick = onRecenter, style = AppButtonStyle.Elevated, enabled = canRecenter) {
                Icon(Lucide.LocateFixed, stringResource(R.string.home_go_to_location), Modifier.size(22.dp))
            }
            MapModeToggle(is3D = is3D, onToggle = onToggle3D)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = AppSpacing.small)
                .padding(bottom = AppSpacing.small),
            contentAlignment = Alignment.Center,
        ) {
            statusButton()
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            InboxButton(unread = inboxUnread, onClick = onInbox)
            FamilyButton(liveCount = liveCount, onClick = onFamily)
            AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, stringResource(R.string.home_feed), Modifier.size(22.dp)) }
            AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, stringResource(R.string.home_messages), Modifier.size(22.dp)) }
            HomeMoreButton(onAlbums = onAlbums, onHelp = onHelp)
            AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, stringResource(R.string.home_create_post), Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun InboxButton(unread: Int, onClick: () -> Unit) {
    val label = if (unread > 0) {
        pluralStringResource(R.plurals.home_inbox_unread, unread, unread)
    } else {
        stringResource(R.string.home_inbox)
    }
    // The badge sits outside the button: inside, the 20 dp icon box is too narrow for two digits.
    Box {
        AppIconButton(onClick = onClick, style = AppButtonStyle.Elevated) {
            Icon(Lucide.Bell, label, modifier = Modifier.size(22.dp))
        }
        if (unread > 0) {
            Badge(Modifier.align(Alignment.TopEnd).clearAndSetSemantics {}) {
                Text(if (unread > 99) "99+" else unread.toString())
            }
        }
    }
}

@Composable
private fun LocationChip(vm: HomeViewModel, modifier: Modifier = Modifier) {
    LocationPermissionButton(vm, modifier = modifier.height(48.dp))
}

@Composable
private fun MapModeToggle(is3D: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val mode = if (is3D) "3D" else "2D"
    val description = stringResource(R.string.home_map_mode_accessibility, mode, if (is3D) "2D" else "3D")
    AppIconButton(
        onClick = onToggle,
        modifier = modifier.semantics {
            selected = is3D
            contentDescription = description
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
