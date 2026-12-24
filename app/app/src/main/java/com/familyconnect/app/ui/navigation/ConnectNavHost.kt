package com.familyconnect.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.ui.chat.ChatScreen
import com.familyconnect.app.ui.chat.ChatViewModel
import com.familyconnect.app.ui.family.FamilyDirectoryScreen
import com.familyconnect.app.ui.family.FamilyDirectoryViewModel
import com.familyconnect.app.ui.family.FamilyMembersScreen
import com.familyconnect.app.ui.family.creategroup.CreateGroupScreen
import com.familyconnect.app.ui.family.creategroup.CreateGroupViewModel
import com.familyconnect.app.ui.family.invite.FamilyInviteScreen
import com.familyconnect.app.ui.family.invite.InviteViewModel
import com.familyconnect.app.ui.family.invite.JoinFamilyScreen
import com.familyconnect.app.ui.family.invite.JoinFamilyViewModel
import com.familyconnect.app.ui.home.HomeScreen
import com.familyconnect.app.ui.home.HomeViewModel
import com.familyconnect.app.ui.help.HelpScreen
import com.familyconnect.app.ui.help.HelpViewModel
import com.familyconnect.app.ui.home.places.CheckInScreen
import com.familyconnect.app.ui.home.places.CheckInViewModel
import com.familyconnect.app.ui.home.places.SavedPlacesScreen
import com.familyconnect.app.ui.home.places.SavedPlacesViewModel
import com.familyconnect.app.ui.home.familymap.FamilyMapViewModel
import com.familyconnect.app.ui.home.familymap.MemberRouteViewModel
import com.familyconnect.app.ui.status.MyStatusViewModel
import com.familyconnect.app.ui.inbox.InboxBadgeViewModel
import com.familyconnect.app.ui.inbox.InboxScreen
import com.familyconnect.app.ui.inbox.InboxTarget
import com.familyconnect.app.ui.inbox.InboxViewModel
import com.familyconnect.app.ui.messages.MessagesScreen
import com.familyconnect.app.ui.messages.MessagesViewModel
import com.familyconnect.app.ui.home.share.ForegroundShareUpdates
import com.familyconnect.app.ui.home.share.ShareLocationScreen
import com.familyconnect.app.ui.home.share.ShareRecipientsScreen
import com.familyconnect.app.ui.home.share.ShareRecipientsViewModel
import com.familyconnect.app.ui.home.share.ShareLocationViewModel
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.moments.capture.CaptureScreen
import com.familyconnect.app.ui.moments.capture.CaptureViewModel
import com.familyconnect.app.ui.moments.detail.MomentDetailScreen
import com.familyconnect.app.ui.moments.detail.MomentDetailViewModel
import com.familyconnect.app.ui.moments.edit.EditMomentScreen
import com.familyconnect.app.ui.moments.edit.EditMomentViewModel
import com.familyconnect.app.ui.moments.feed.FeedScreen
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.moments.feed.FeedViewModel
import com.familyconnect.app.ui.moments.albums.AlbumsScreen
import com.familyconnect.app.ui.moments.albums.AlbumsViewModel
import com.familyconnect.app.ui.context.ContextScreen
import com.familyconnect.app.ui.context.ContextViewModel
import com.familyconnect.app.ui.settings.SettingsScreen
import com.familyconnect.app.ui.settings.SettingsViewModel

/** Starts fast and settles gently. */
private val ScreenMotion = tween<IntOffset>(350, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))

@Composable
internal fun ConnectNavHost(pendingInvites: PendingInviteStore) {
    val nav = rememberNavController()
    // A pending invite link (opened signed-out or while the app was running) routes to the
    // join screen once this signed-in graph exists; JoinFamilyViewModel takes the token.
    val pendingToken by pendingInvites.token.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(pendingToken) {
        if (pendingToken != null) nav.navigate("join-family") { launchSingleTop = true }
    }
    fun back() { nav.popBackStack() }
    fun openFamily(familyId: String) {
        nav.navigate("families/${Uri.encode(familyId)}") {
            popUpTo("families")
            launchSingleTop = true
        }
    }
    fun openChat(conversation: Conversation) {
        val peer = conversation.peerUserId?.let { "&peer=${Uri.encode(it)}" }.orEmpty()
        nav.navigate("chat/${Uri.encode(conversation.familyId)}?name=${Uri.encode(conversation.name)}$peer") {
            popUpTo("map")
            launchSingleTop = true
        }
    }

    NavHost(
        navController = nav,
        startDestination = "map",
        // The new screen slides over the old one, which moves only a little, so the change reads as depth.
        enterTransition = { slideInHorizontally(ScreenMotion) { it } },
        exitTransition = { slideOutHorizontally(ScreenMotion) { -it / 4 } },
        popEnterTransition = { slideInHorizontally(ScreenMotion) { -it / 4 } },
        popExitTransition = { slideOutHorizontally(ScreenMotion) { it } },
    ) {
        composable("map") { entry ->
            var showMessages by rememberSaveable { mutableStateOf(false) }
            MapDestination(nav, entry, onMessages = { showMessages = true })
            if (showMessages) {
                val vm: MessagesViewModel = hiltViewModel()
                MessagesScreen(vm, onDismiss = { showMessages = false }, onCreateOrJoin = {
                    showMessages = false
                    nav.navigate("families")
                }, onChat = {
                    showMessages = false
                    openChat(it)
                })
            }
        }
        composable("inbox") {
            val vm: InboxViewModel = hiltViewModel()
            InboxScreen(vm, onBack = ::back, onOpen = { target -> nav.openInboxTarget(target) })
        }
        composable("help") {
            val vm: HelpViewModel = hiltViewModel()
            HelpScreen(vm, onBack = ::back, onFamilies = { nav.navigate("families") }, onChat = { familyId ->
                nav.navigate("chat/${Uri.encode(familyId)}") { launchSingleTop = true }
            })
        }
        composable("families") {
            val vm: FamilyDirectoryViewModel = hiltViewModel()
            FamilyDirectoryScreen(
                vm,
                onBack = ::back,
                onCreate = { nav.navigate("create-group") },
                onFamily = ::openFamily,
                onJoin = { nav.navigate("join-family") { launchSingleTop = true } },
            )
        }
        composable(
            "families/{familyId}",
            arguments = listOf(navArgument("familyId") { type = NavType.StringType }),
        ) {
            val vm: FamilyDirectoryViewModel = hiltViewModel()
            FamilyMembersScreen(vm, onBack = ::back, onInvite = { familyId ->
                nav.navigate("families/${Uri.encode(familyId)}/invite") { launchSingleTop = true }
            })
        }
        composable(
            "families/{familyId}/invite",
            arguments = listOf(navArgument("familyId") { type = NavType.StringType }),
        ) {
            val vm: InviteViewModel = hiltViewModel()
            FamilyInviteScreen(vm, onBack = ::back)
        }
        composable("join-family") {
            val vm: JoinFamilyViewModel = hiltViewModel()
            JoinFamilyScreen(vm, onBack = ::back, onJoined = ::openFamily)
        }
        composable("create-group") {
            val vm: CreateGroupViewModel = hiltViewModel()
            CreateGroupScreen(vm, onBack = ::back, onCreated = ::openFamily)
        }
        composable("share-recipients") {
            val vm: ShareRecipientsViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            ShareRecipientsScreen(
                vm = vm,
                onBack = ::back,
                onClosed = { message ->
                    toast.show(message)
                    back()
                },
            )
        }
        composable("share-location") {
            val vm: ShareLocationViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            ShareLocationScreen(
                vm = vm,
                onBack = ::back,
                onStarted = { message ->
                    message?.let { toast.show(it) }
                    back()
                },
            )
        }
        composable(
            "chat/{familyId}?name={name}&peer={peer}",
            arguments = listOf(
                navArgument("familyId") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType; nullable = true },
                // The other Family Member of a direct conversation; absent for the group chat.
                navArgument("peer") { type = NavType.StringType; nullable = true },
            ),
        ) {
            val vm: ChatViewModel = hiltViewModel()
            ChatScreen(vm, onBack = ::back)
        }
        composable("feed") {
            val vm: FeedViewModel = hiltViewModel()
            FeedScreen(
                vm,
                onBack = ::back,
                onCamera = { nav.navigate("capture") },
                onOpenMoment = { moment -> nav.navigate("moment/${moment.id}?familyId=${moment.familyId}") { launchSingleTop = true } },
                onEditMoment = { moment -> nav.navigate("moment/${moment.id}/edit?familyId=${moment.familyId}") { launchSingleTop = true } },
                onPlace = { place -> nav.navigateToMomentPlace(place) },
            )
        }
        composable("albums") {
            val vm: AlbumsViewModel = hiltViewModel()
            AlbumsScreen(
                vm,
                onBack = ::back,
                onOpenMoment = { moment ->
                    nav.navigate("moment/${moment.id}?familyId=${moment.familyId}") { launchSingleTop = true }
                },
            )
        }
        composable(
            "moment/{${MomentDetailViewModel.MOMENT_ID_ARG}}?familyId={familyId}",
            arguments = listOf(
                navArgument(MomentDetailViewModel.MOMENT_ID_ARG) { type = NavType.StringType },
                navArgument("familyId") { type = NavType.StringType },
            ),
        ) {
            val vm: MomentDetailViewModel = hiltViewModel()
            MomentDetailScreen(
                vm,
                onBack = ::back,
                onPlace = { place -> nav.navigateToMomentPlace(place) },
                onEdit = { id -> nav.navigate("moment/$id/edit?familyId=${vm.moment.value?.familyId}") { launchSingleTop = true } },
            )
        }
        composable(
            "moment/{${EditMomentViewModel.MOMENT_ID_ARG}}/edit?familyId={familyId}",
            arguments = listOf(
                navArgument(EditMomentViewModel.MOMENT_ID_ARG) { type = NavType.StringType },
                navArgument("familyId") { type = NavType.StringType },
            ),
        ) {
            val vm: EditMomentViewModel = hiltViewModel()
            EditMomentScreen(vm, onBack = ::back)
        }
        composable("capture") {
            val vm: CaptureViewModel = hiltViewModel()
            val toast = LocalAppToastState.current
            val momentPosted = stringResource(R.string.navigation_moment_posted)
            val momentQueued = stringResource(R.string.navigation_moment_queued)
            CaptureScreen(
                vm = vm,
                onBack = ::back,
                onPosted = {
                    nav.previousBackStackEntry?.savedStateHandle?.set(FeedViewModel.REFRESH_ARG, true)
                    toast.show(momentPosted)
                    back()
                },
                onQueued = {
                    toast.show(momentQueued)
                    back()
                },
            )
        }
        composable(
            "families/{familyId}/places",
            arguments = listOf(navArgument("familyId") { type = NavType.StringType }),
        ) {
            val vm: SavedPlacesViewModel = hiltViewModel()
            SavedPlacesScreen(vm, onBack = ::back)
        }
        composable(
            "families/{familyId}/checkins",
            arguments = listOf(navArgument("familyId") { type = NavType.StringType }),
        ) {
            val vm: CheckInViewModel = hiltViewModel()
            CheckInScreen(vm, onBack = ::back)
        }
        composable("context") {
            val vm: ContextViewModel = hiltViewModel()
            ContextScreen(vm, onBack = ::back)
        }
        composable("settings") {
            val vm: SettingsViewModel = hiltViewModel()
            SettingsScreen(
                vm,
                onBack = ::back,
                onContext = { nav.navigate("context") },
                onFamilies = { nav.navigate("families") },
                onSavedPlaces = { id -> nav.navigate("families/${Uri.encode(id)}/places") { launchSingleTop = true } },
                onCheckIns = { id -> nav.navigate("families/${Uri.encode(id)}/checkins") { launchSingleTop = true } },
            )
        }
    }

    ForegroundShareUpdates()
}

@Composable
private fun MapDestination(nav: NavHostController, entry: NavBackStackEntry, onMessages: () -> Unit) {
    val vm: HomeViewModel = hiltViewModel(entry)
    val familyVm: FamilyMapViewModel = hiltViewModel(entry)
    val routeVm: MemberRouteViewModel = hiltViewModel(entry)
    val statusVm: MyStatusViewModel = hiltViewModel(entry)
    val placeLabel by entry.savedStateHandle.getStateFlow<String?>(PLACE_LABEL_KEY, null).collectAsStateWithLifecycle()
    val placeLat by entry.savedStateHandle.getStateFlow<Double?>(PLACE_LAT_KEY, null).collectAsStateWithLifecycle()
    val placeLon by entry.savedStateHandle.getStateFlow<Double?>(PLACE_LON_KEY, null).collectAsStateWithLifecycle()
    val place = placeLabel?.let { MomentPlace(it, placeLat, placeLon) }
    val shouldCenterPlace by entry.savedStateHandle.getStateFlow(PLACE_PENDING_KEY, false).collectAsStateWithLifecycle()
    val inboxVm: InboxBadgeViewModel = hiltViewModel(entry)
    val inboxUnread by inboxVm.count.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(inboxVm, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { inboxVm.refreshWhileVisible() }
    }
    HomeScreen(
        vm = vm,
        familyVm = familyVm,
        routeVm = routeVm,
        statusVm = statusVm,
        place = place,
        shouldCenterPlace = shouldCenterPlace,
        onPlaceCentered = { entry.savedStateHandle[PLACE_PENDING_KEY] = false },
        onSettings = { nav.navigate("settings") },
        inboxUnread = inboxUnread,
        onInbox = { nav.navigate("inbox") { launchSingleTop = true } },
        onManageFamilies = { nav.navigate("families") { launchSingleTop = true } },
        onMessages = onMessages,
        onFeed = { nav.navigate("feed") },
        onAlbums = { nav.navigate("albums") },
        onCamera = { nav.navigate("capture") },
        onShareLocation = { nav.navigate("share-location") { launchSingleTop = true } },
        onShareRecipients = { nav.navigate("share-recipients") { launchSingleTop = true } },
        onHelp = { nav.navigate("help") { launchSingleTop = true } },
    )
}

private const val PLACE_LABEL_KEY = "place"
private const val PLACE_LAT_KEY = "placeLat"
private const val PLACE_LON_KEY = "placeLon"
private const val PLACE_PENDING_KEY = "placePending"

/** Back from a target returns to the Inbox. */
private fun NavHostController.openInboxTarget(target: InboxTarget) {
    val route = when (target) {
        is InboxTarget.FamilyMembers -> "families/${Uri.encode(target.familyId)}"
        is InboxTarget.Moment -> "moment/${Uri.encode(target.momentId)}?familyId=${Uri.encode(target.familyId)}"
        is InboxTarget.GroupChat -> "chat/${Uri.encode(target.familyId)}"
        is InboxTarget.DirectChat -> {
            val name = target.peerName?.let { "name=${Uri.encode(it)}&" }.orEmpty()
            "chat/${Uri.encode(target.familyId)}?${name}peer=${Uri.encode(target.peerUserId)}"
        }
        is InboxTarget.CheckIns -> "families/${Uri.encode(target.familyId)}/checkins"
    }
    navigate(route) { launchSingleTop = true }
}

private fun NavHostController.navigateToMomentPlace(place: MomentPlace) {
    if (!place.hasCoordinates) return
    val map = getBackStackEntry("map").savedStateHandle
    map[PLACE_LABEL_KEY] = place.label
    map[PLACE_LAT_KEY] = place.lat
    map[PLACE_LON_KEY] = place.lon
    map[PLACE_PENDING_KEY] = true
    popBackStack("map", inclusive = false)
}
