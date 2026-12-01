package com.familyconnect.app.ui.home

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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.core.location.LocationRecovery
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.familymap.FamilyButton
import com.familyconnect.app.ui.home.familymap.FamilyMapUiState
import com.familyconnect.app.ui.home.familymap.FamilyMapViewModel
import com.familyconnect.app.ui.home.familymap.FamilyMembersSheet
import com.familyconnect.app.ui.home.familymap.MapFallbackPanel
import com.familyconnect.app.ui.home.familymap.MemberCard
import com.familyconnect.app.ui.home.familymap.MemberRouteUiState
import com.familyconnect.app.ui.home.familymap.MemberRouteViewModel
import com.familyconnect.app.ui.home.share.ShareLocationButton
import com.familyconnect.app.ui.home.share.SharingStatusUiState
import com.familyconnect.app.ui.home.share.StopSharingBar
import org.maplibre.android.geometry.LatLng

@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    familyVm: FamilyMapViewModel,
    routeVm: MemberRouteViewModel,
    place: String?,
    onSettings: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onCamera: () -> Unit,
    onShareLocation: () -> Unit,
    unreadCount: Int = 0,
    onInbox: () -> Unit = {},
    sharing: SharingStatusUiState = SharingStatusUiState.NotSharing,
    onStopSharing: () -> Unit = {},
    onDismissSharingPause: () -> Unit = {},
) {
    val is3D by vm.is3D.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
    val isLocationEnabled by vm.isLocationEnabled.collectAsStateWithLifecycle()
    val recovery by vm.recovery.collectAsStateWithLifecycle()
    val sharingStopped by vm.sharingStopped.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(sharingStopped) {
        val reason = sharingStopped ?: return@LaunchedEffect
        val cause = if (reason == LocationRecovery.PERMISSION_REVOKED) "location permission was turned off" else "Location was turned off"
        toast.show("Sharing stopped because $cause. Share again when it is back on.", type = AppToastType.Warning)
        vm.sharingStoppedShown()
    }
    val isLocating = locationStatus == "Getting location…"
    val canShare = isLocationEnabled && location != null
    val familyState by familyVm.state.collectAsStateWithLifecycle()
    val selectedUserId by familyVm.selectedUserId.collectAsStateWithLifecycle()
    val routeState by routeVm.state.collectAsStateWithLifecycle()
    val members = (familyState as? FamilyMapUiState.Content)?.members.orEmpty()
    val selectedMember = members.firstOrNull { it.userId == selectedUserId }
    val liveCount = members.count { it.freshness == Freshness.FRESH }
    // Poll the server's freshness only while the map is on screen (started), not in the background.
    LifecycleStartEffect(familyVm) {
        familyVm.startAutoRefresh()
        onStopOrDispose { familyVm.stopAutoRefresh() }
    }
    var showFamily by rememberSaveable { mutableStateOf(false) }
    var mapRetry by remember { mutableStateOf<(() -> Unit)?>(null) }
    var measuringUserId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedUserId) { if (selectedUserId != measuringUserId) measuringUserId = null }
    val myFix = location?.takeIf { isLocationEnabled }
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

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        OpenStreetMap(
            vm = vm,
            location = location,
            modifier = Modifier.fillMaxSize(),
            members = members,
            selectedUserId = selectedUserId,
            // While measuring, a tap on empty map must not dismiss the card; only its close button does.
            onMemberClick = { if (it != null || !isMeasuring) familyVm.select(it) },
            measurePath = measurePath,
            measureDashed = routeState !is MemberRouteUiState.Ready,
            onMapErrorChange = { mapRetry = it },
        )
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
                        isSharing = sharing is SharingStatusUiState.Sharing,
                    )
                }
                Row(
                    modifier = Modifier.padding(start = AppSpacing.medium),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
                ) {
                    InboxButton(unreadCount, onInbox)
                    AppIconButton(onClick = onSettings, style = AppButtonStyle.Elevated) {
                        Icon(Lucide.Settings, "Settings", modifier = Modifier.size(24.dp))
                    }
                }
            }
            (sharing as? SharingStatusUiState.Sharing)?.let { StopSharingBar(it, onStopSharing, onDismissSharingPause) }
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
            recovery?.let { LocationRecoveryBanner(it, Modifier.padding(top = AppSpacing.small)) }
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
                        onFamily = {
                            showFamily = true
                            familyVm.refresh()
                        },
                        onFeed = onFeed,
                        onMessages = onMessages,
                        onCamera = onCamera,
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
                onDismiss = { showFamily = false },
            )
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
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(
            modifier = Modifier.padding(bottom = AppSpacing.small),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            AppIconButton(onClick = onRecenter, style = AppButtonStyle.Elevated, enabled = canRecenter) {
                Icon(Lucide.LocateFixed, "Go to my location", Modifier.size(22.dp))
            }
            MapModeToggle(is3D = is3D, onToggle = onToggle3D)
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            FamilyButton(liveCount = liveCount, onClick = onFamily)
            AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, "Feed", Modifier.size(22.dp)) }
            AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, "Messages", Modifier.size(22.dp)) }
            AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, "Create post", Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun InboxButton(unreadCount: Int, onClick: () -> Unit) {
    val label = if (unreadCount > 0) "Inbox, $unreadCount unread" else "Inbox"
    BadgedBox(badge = {
        if (unreadCount > 0) Badge { Text(if (unreadCount > 99) "99+" else unreadCount.toString()) }
    }) {
        AppIconButton(onClick = onClick, style = AppButtonStyle.Elevated) {
            Icon(Lucide.Bell, label, modifier = Modifier.size(24.dp))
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
