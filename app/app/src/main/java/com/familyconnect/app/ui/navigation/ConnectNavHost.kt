package com.familyconnect.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.ui.template.TemplateScreen
import com.familyconnect.app.ui.template.TemplateViewModel
import com.familyconnect.app.ui.chat.thread.ChatThreadScreen
import com.familyconnect.app.ui.chat.thread.ChatThreadViewModel
import com.familyconnect.app.ui.family.connections.ConnectionOptionsScreen
import com.familyconnect.app.ui.family.connections.ConnectionOptionsViewModel
import com.familyconnect.app.ui.family.creategroup.CreateGroupScreen
import com.familyconnect.app.ui.family.creategroup.CreateGroupViewModel
import com.familyconnect.app.ui.family.qr.QRScreen
import com.familyconnect.app.ui.home.HomeScreen
import com.familyconnect.app.ui.home.HomeViewModel
import com.familyconnect.app.ui.home.familymap.FamilyMapViewModel
import com.familyconnect.app.ui.home.familymap.MemberRouteViewModel
import com.familyconnect.app.ui.messages.MessagesScreen
import com.familyconnect.app.ui.messages.MessagesViewModel
import com.familyconnect.app.ui.messages.OpenChat
import com.familyconnect.app.ui.home.share.ShareLocationScreen
import com.familyconnect.app.ui.home.share.ShareLocationViewModel
import com.familyconnect.app.ui.inbox.InboxScreen
import com.familyconnect.app.ui.inbox.InboxViewModel
import com.familyconnect.app.ui.inbox.UnreadBadgeViewModel
import com.familyconnect.app.model.InboxTarget
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.realtime.FollowRealtimeEffect
import com.familyconnect.app.ui.moments.capture.CaptureScreen
import com.familyconnect.app.ui.moments.capture.CaptureViewModel
import com.familyconnect.app.ui.moments.feed.FeedScreen
import com.familyconnect.app.ui.moments.feed.FeedUiState
import com.familyconnect.app.ui.moments.feed.FeedViewModel
import com.familyconnect.app.ui.moments.detail.MomentDetailScreen
import com.familyconnect.app.ui.moments.detail.MomentDetailViewModel
import com.familyconnect.app.ui.places.CheckinTimelineScreen
import com.familyconnect.app.ui.places.CheckinTimelineViewModel
import com.familyconnect.app.ui.places.PlacesScreen
import com.familyconnect.app.ui.places.PlacesViewModel
import com.familyconnect.app.ui.settings.SettingsScreen
import com.familyconnect.app.ui.settings.SettingsViewModel

@Composable
internal fun ConnectNavHost() {
    val nav = rememberNavController()
    fun back() { nav.popBackStack() }
    fun openChat(chat: OpenChat) {
        nav.navigate("chat/${Uri.encode(chat.conversationId)}?${ChatThreadViewModel.TITLE}=${Uri.encode(chat.title)}") {
            popUpTo("map")
            launchSingleTop = true
        }
    }

    NavHost(
        navController = nav,
        startDestination = "map",
        enterTransition = { slideInHorizontally(animationSpec = tween(300)) { it } },
        exitTransition = { slideOutHorizontally(animationSpec = tween(300)) { -it } },
        popEnterTransition = { slideInHorizontally(animationSpec = tween(300)) { -it } },
        popExitTransition = { slideOutHorizontally(animationSpec = tween(300)) { it } },
    ) {
        composable("map") { entry ->
            var showMessages by rememberSaveable { mutableStateOf(false) }
            MapDestination(nav, entry, onMessages = { showMessages = true })
            if (showMessages) {
                val vm: MessagesViewModel = hiltViewModel()
                MessagesScreen(vm, onDismiss = { showMessages = false }, onCreateOrJoin = {
                    showMessages = false
                    nav.navigate("connections")
                }, onChat = {
                    showMessages = false
                    openChat(it)
                })
            }
        }
        composable("connections") {
            val vm: ConnectionOptionsViewModel = hiltViewModel()
            ConnectionOptionsScreen(vm, onBack = ::back, onCreateGroup = {
                nav.navigate("create-group")
            }, onScanQR = { nav.navigate("scan-qr") })
        }
        composable("create-group") {
            val vm: CreateGroupViewModel = hiltViewModel()
            CreateGroupScreen(vm, onBack = ::back)
        }
        composable("share-location") {
            val vm: ShareLocationViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            ShareLocationScreen(
                vm = vm,
                onBack = ::back,
                onStart = {
                    toast.show("Location sharing is coming soon.")
                    back()
                },
            )
        }
        composable("inbox") {
            val vm: InboxViewModel = hiltViewModel()
            InboxScreen(vm, onBack = ::back, onOpen = { openInboxTarget(nav, it) })
        }
        composable("scan-qr") {
            QRScreen(onBack = ::back)
        }
        // Group chat and DM threads. "chat/{id}" without a title (as the Inbox opens it) still matches.
        composable(
            "chat/{${ChatThreadViewModel.CONVERSATION_ID}}?${ChatThreadViewModel.TITLE}={${ChatThreadViewModel.TITLE}}",
            arguments = listOf(
                navArgument(ChatThreadViewModel.CONVERSATION_ID) { type = NavType.StringType },
                navArgument(ChatThreadViewModel.TITLE) { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) {
            val vm: ChatThreadViewModel = hiltViewModel()
            ChatThreadScreen(vm, onBack = ::back, onOpenLocation = { lat, lon ->
                // T09: open the snapshot on the family map. It is a fixed point, never live tracking.
                val map = runCatching { nav.getBackStackEntry("map") }.getOrNull() ?: return@ChatThreadScreen
                map.savedStateHandle[SNAPSHOT] = doubleArrayOf(lat, lon)
                nav.popBackStack("map", inclusive = false)
            })
        }
        composable("feed") {
            val vm: FeedViewModel = hiltViewModel()
            FeedScreen(vm, onBack = ::back, onCreate = {
                val familyId = (vm.state.value as? FeedUiState.Ready)?.context?.familyId
                nav.navigate(if (familyId == null) "capture" else "capture?${CaptureViewModel.FAMILY_ID}=${Uri.encode(familyId)}")
            }, onOpen = { nav.navigate("moment/${Uri.encode(it)}") })
        }
        composable(
            "capture?${CaptureViewModel.FAMILY_ID}={${CaptureViewModel.FAMILY_ID}}&${CaptureViewModel.MOMENT_ID}={${CaptureViewModel.MOMENT_ID}}",
            arguments = listOf(
                navArgument(CaptureViewModel.FAMILY_ID) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(CaptureViewModel.MOMENT_ID) { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            val vm: CaptureViewModel = hiltViewModel()
            val editing = entry.arguments?.getString(CaptureViewModel.MOMENT_ID) != null
            CaptureScreen(vm, onBack = ::back, onPosted = {
                if (editing) {
                    // Back to the moment, which reloads to show the change.
                    nav.previousBackStackEntry?.savedStateHandle?.set(MOMENT_EDITED, true)
                    back()
                } else if (!nav.popBackStack("feed", inclusive = false)) {
                    // From the map, show the feed with the new moment; from the feed, go back to it.
                    nav.navigate("feed") { popUpTo("map") }
                }
            })
        }
        composable(
            "moment/{${MomentDetailViewModel.MOMENT_ID}}",
            arguments = listOf(navArgument(MomentDetailViewModel.MOMENT_ID) { type = NavType.StringType }),
        ) { entry ->
            val vm: MomentDetailViewModel = hiltViewModel()
            val edited by entry.savedStateHandle.getStateFlow(MOMENT_EDITED, false).collectAsStateWithLifecycle()
            LaunchedEffect(edited) {
                if (edited) {
                    entry.savedStateHandle[MOMENT_EDITED] = false
                    vm.load()
                }
            }
            MomentDetailScreen(vm, onBack = ::back, onEdit = { familyId, momentId ->
                nav.navigate(
                    "capture?${CaptureViewModel.FAMILY_ID}=${Uri.encode(familyId)}&${CaptureViewModel.MOMENT_ID}=${Uri.encode(momentId)}",
                )
            })
        }
        composable("places") {
            val vm: PlacesViewModel = hiltViewModel()
            PlacesScreen(vm, onBack = ::back, onTimeline = { nav.navigate("checkins") })
        }
        composable("checkins") {
            val vm: CheckinTimelineViewModel = hiltViewModel()
            CheckinTimelineScreen(vm, onBack = ::back)
        }
        if (BuildConfig.DEBUG) {
            composable("state-template") {
                val vm: TemplateViewModel = hiltViewModel()
                TemplateScreen(vm, onBack = ::back)
            }
        }
        composable("settings") {
            val vm: SettingsViewModel = hiltViewModel()
            SettingsScreen(vm, onBack = ::back, onTemplate = { nav.navigate("state-template") })
        }
    }
}

@Composable
private fun MapDestination(nav: NavHostController, entry: NavBackStackEntry, onMessages: () -> Unit) {
    val vm: HomeViewModel = hiltViewModel(entry)
    val familyVm: FamilyMapViewModel = hiltViewModel(entry)
    val routeVm: MemberRouteViewModel = hiltViewModel(entry)
    val badgeVm: UnreadBadgeViewModel = hiltViewModel(entry)
    val unreadCount by badgeVm.count.collectAsStateWithLifecycle()
    LifecycleResumeEffect(badgeVm) {
        badgeVm.refresh()
        onPauseOrDispose {}
    }
    FollowRealtimeEffect(badgeVm) { badgeVm.followRealtime() }
    val place by entry.savedStateHandle.getStateFlow<String?>("place", null).collectAsStateWithLifecycle()
    val snapshot by entry.savedStateHandle.getStateFlow<DoubleArray?>(SNAPSHOT, null).collectAsStateWithLifecycle()
    LaunchedEffect(snapshot) {
        val point = snapshot ?: return@LaunchedEffect
        vm.focusOn(point[0], point[1])
        entry.savedStateHandle["place"] = "Shared location"
        entry.savedStateHandle[SNAPSHOT] = null
    }
    HomeScreen(
        vm = vm,
        familyVm = familyVm,
        routeVm = routeVm,
        place = place,
        onSettings = { nav.navigate("settings") },
        onMessages = onMessages,
        onFeed = { nav.navigate("feed") },
        onPlaces = { nav.navigate("places") },
        onCamera = { nav.navigate("capture") },
        onShareLocation = { nav.navigate("share-location") { launchSingleTop = true } },
        unreadCount = unreadCount,
        onInbox = { nav.navigate("inbox") { launchSingleTop = true } },
    )
}

/** Map back-stack key for a chat location snapshot to center on: `doubleArrayOf(lat, lon)`. */
private const val SNAPSHOT = "snapshot"

/** Opens what an Inbox row points at. Rows stay in the back stack so Back returns to the Inbox. */
private fun openInboxTarget(nav: NavHostController, target: InboxTarget) {
    when (target) {
        is InboxTarget.Conversation -> nav.navigate("chat/${Uri.encode(target.conversationId)}")
        is InboxTarget.Moment -> nav.navigate("moment/${Uri.encode(target.momentId)}")
        is InboxTarget.CheckIn -> nav.navigate("checkins")
        // TODO(F19): open the member's profile once a profile screen exists.
        is InboxTarget.Member -> nav.popBackStack("map", inclusive = false)
        InboxTarget.None -> Unit
    }
}

/** Set on the moment screen's back stack entry after its moment was edited, so it reloads. */
private const val MOMENT_EDITED = "moment_edited"
