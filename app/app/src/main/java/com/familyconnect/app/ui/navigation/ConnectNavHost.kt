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
import com.familyconnect.app.ui.chat.ChatScreen
import com.familyconnect.app.ui.chat.ChatViewModel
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
import com.familyconnect.app.ui.home.share.ShareLocationScreen
import com.familyconnect.app.ui.home.share.ShareLocationViewModel
import com.familyconnect.app.ui.home.share.SharingStatusViewModel
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.model.Conversation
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
    fun openChat(conversation: Conversation) {
        nav.navigate("chat/${Uri.encode(conversation.id)}") {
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
                MessagesScreen(vm, onDismiss = { showMessages = false }, onAdd = {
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
            FamilyMembersScreen(vm, onBack = ::back)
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
        composable("scan-qr") {
            QRScreen(onBack = ::back)
        }
        composable(
            "chat/{conversationId}",
            arguments = listOf(navArgument("conversationId") { type = NavType.StringType }),
        ) { entry ->
            val vm: ChatViewModel = hiltViewModel()
            if (vm.conversation != null) ChatScreen(vm, onBack = ::back)
            else LaunchedEffect(entry) { back() }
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
        sharing = sharing,
        onStopSharing = sharingVm::stopSharing,
    )
}
