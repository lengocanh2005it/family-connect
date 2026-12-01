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
import com.familyconnect.app.ui.family.members.FamilyMembersScreen
import com.familyconnect.app.ui.family.members.FamilyMembersViewModel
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
import com.familyconnect.app.ui.home.share.SharingStatusViewModel
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.realtime.FollowRealtimeEffect
import com.familyconnect.app.ui.moments.capture.CaptureScreen
import com.familyconnect.app.ui.moments.capture.CaptureViewModel
import com.familyconnect.app.ui.moments.feed.FeedScreen
import com.familyconnect.app.ui.moments.feed.FeedViewModel
import com.familyconnect.app.ui.settings.SettingsScreen
import com.familyconnect.app.ui.settings.SettingsViewModel
import com.familyconnect.app.ui.settings.context.ContextScreen
import com.familyconnect.app.ui.settings.context.ContextViewModel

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
            CreateGroupScreen(vm, onBack = ::back, onCreated = { familyId ->
                nav.navigate("family/${Uri.encode(familyId)}/members") {
                    popUpTo("map")
                    launchSingleTop = true
                }
            })
        }
        composable(
            "family/{${FamilyMembersViewModel.ARG_FAMILY_ID}}/members",
            arguments = listOf(navArgument(FamilyMembersViewModel.ARG_FAMILY_ID) { type = NavType.StringType }),
        ) {
            val vm: FamilyMembersViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            FamilyMembersScreen(vm, onBack = ::back, onLeft = {
                toast.show("You are no longer in that family.")
                nav.popBackStack("map", inclusive = false)
            })
        }
        composable("share-location") {
            val vm: ShareLocationViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            ShareLocationScreen(
                vm = vm,
                onBack = ::back,
                onStarted = {
                    toast.show("You are sharing your location.")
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
            ChatThreadScreen(vm, onBack = ::back)
        }
        composable("feed") {
            val vm: FeedViewModel = hiltViewModel()
            FeedScreen(vm, onBack = ::back, onCamera = { nav.navigate("capture") }, onPlace = { place ->
                nav.getBackStackEntry("map").savedStateHandle["place"] = place
                nav.popBackStack("map", inclusive = false)
            })
        }
        composable("capture") {
            val vm: CaptureViewModel = hiltViewModel()
            CaptureScreen(vm, onBack = { vm.discardPhoto(); back() })
        }
        if (BuildConfig.DEBUG) {
            composable("state-template") {
                val vm: TemplateViewModel = hiltViewModel()
                TemplateScreen(vm, onBack = ::back)
            }
        }
        composable("settings") {
            val vm: SettingsViewModel = hiltViewModel()
            SettingsScreen(
                vm,
                onBack = ::back,
                onContext = { nav.navigate("context") { launchSingleTop = true } },
                onTemplate = { nav.navigate("state-template") },
                // Leaving (and the owner's transfer flow) lives on the members screen (#30).
                onOpenFamily = { familyId -> nav.navigate("family/${Uri.encode(familyId)}/members") },
            )
        }
        composable("context") {
            val vm: ContextViewModel = hiltViewModel()
            ContextScreen(vm, onBack = ::back)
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
    val sharingVm: SharingStatusViewModel = hiltViewModel(entry)
    val sharing by sharingVm.state.collectAsStateWithLifecycle()
    val place by entry.savedStateHandle.getStateFlow<String?>("place", null).collectAsStateWithLifecycle()
    HomeScreen(
        vm = vm,
        familyVm = familyVm,
        routeVm = routeVm,
        place = place,
        onSettings = { nav.navigate("settings") },
        onMessages = onMessages,
        onFeed = { nav.navigate("feed") },
        onCamera = { nav.navigate("capture") },
        onShareLocation = { nav.navigate("share-location") { launchSingleTop = true } },
        unreadCount = unreadCount,
        onInbox = { nav.navigate("inbox") { launchSingleTop = true } },
        sharing = sharing,
        onStopSharing = sharingVm::stopSharing,
        onDismissSharingPause = sharingVm::dismissPauseNotice,
    )
}

/** Opens what an Inbox row points at. Rows stay in the back stack so Back returns to the Inbox. */
private fun openInboxTarget(nav: NavHostController, target: InboxTarget) {
    when (target) {
        is InboxTarget.Conversation -> nav.navigate("chat/${Uri.encode(target.conversationId)}")
        // TODO(F19): scroll to target.momentId and open its comments once the feed loads moments from the API.
        is InboxTarget.Moment -> nav.navigate("feed")
        // TODO(F19): open the check-in on the map once check-ins have a destination.
        is InboxTarget.CheckIn -> nav.popBackStack("map", inclusive = false)
        // TODO(F19): open the member's profile once a profile screen exists.
        is InboxTarget.Member -> nav.popBackStack("map", inclusive = false)
        InboxTarget.None -> Unit
    }
}
