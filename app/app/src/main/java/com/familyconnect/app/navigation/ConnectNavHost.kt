package com.familyconnect.app.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.familyconnect.app.template.TemplateScreen
import com.familyconnect.app.template.TemplateViewModel
import com.familyconnect.app.chat.ChatScreen
import com.familyconnect.app.chat.ChatViewModel
import com.familyconnect.app.family.connections.ConnectionOptionsScreen
import com.familyconnect.app.family.connections.ConnectionOptionsViewModel
import com.familyconnect.app.family.creategroup.CreateGroupScreen
import com.familyconnect.app.family.creategroup.CreateGroupViewModel
import com.familyconnect.app.family.qr.QRScreen
import com.familyconnect.app.home.HomeScreen
import com.familyconnect.app.home.HomeViewModel
import com.familyconnect.app.messages.MessagesScreen
import com.familyconnect.app.messages.MessagesViewModel
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.moments.capture.CaptureScreen
import com.familyconnect.app.moments.capture.CaptureViewModel
import com.familyconnect.app.moments.feed.FeedScreen
import com.familyconnect.app.moments.feed.FeedViewModel
import com.familyconnect.app.settings.SettingsScreen
import com.familyconnect.app.settings.SettingsViewModel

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
        composable(
            "map",
            enterTransition = {
                if (initialState.destination.route == "messages") EnterTransition.None else null
            },
            exitTransition = {
                if (targetState.destination.route == "messages") ExitTransition.None else null
            },
        ) { entry -> MapDestination(nav, entry) }
        // The native sheet owns the animation; its map backdrop must stay still.
        composable(
            "messages",
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
        ) { entry ->
            val mapEntry = remember(entry) { nav.getBackStackEntry("map") }
            val vm: MessagesViewModel = hiltViewModel()
            MapDestination(nav, mapEntry)
            MessagesScreen(vm, onDismiss = ::back, onAdd = {
                nav.navigate("connections") {
                    popUpTo("messages") { inclusive = true }
                }
            }, onChat = ::openChat)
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
            SettingsScreen(vm, onBack = ::back, onTemplate = { nav.navigate("state-template") })
        }
    }
}

@Composable
private fun MapDestination(nav: NavHostController, entry: NavBackStackEntry) {
    // Messages renders the map behind its sheet using the map destination's VM.
    val vm: HomeViewModel = hiltViewModel(entry)
    val place by entry.savedStateHandle.getStateFlow<String?>("place", null).collectAsStateWithLifecycle()
    HomeScreen(
        vm = vm,
        place = place,
        onSettings = { nav.navigate("settings") },
        onMessages = { nav.navigate("messages") },
        onFeed = { nav.navigate("feed") },
        onCamera = { nav.navigate("capture") },
    )
}
