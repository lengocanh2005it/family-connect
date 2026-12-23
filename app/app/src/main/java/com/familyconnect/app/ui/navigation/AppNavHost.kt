package com.familyconnect.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.AppUpdateRequiredState
import com.familyconnect.app.ui.auth.LoginScreen
import com.familyconnect.app.ui.auth.LoginViewModel
import com.familyconnect.app.ui.auth.RegisterScreen
import com.familyconnect.app.ui.auth.RegisterViewModel
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.auth.SessionUnavailableScreen
import com.familyconnect.app.ui.auth.UpdateRequiredScreen
import com.familyconnect.app.ui.auth.openAppUpdate
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore

private const val REGISTERED_EMAIL = "registeredEmail"

@Composable
fun AppNavHost(
    state: SessionState,
    onRetry: () -> Unit,
    pendingInvites: PendingInviteStore,
    updateRequiredState: AppUpdateRequiredState,
    onStopSharing: (suspend () -> ApiResult<Unit>)? = null,
    onLogout: (() -> Unit)? = null,
) {
    val updateRequired by updateRequiredState.required.collectAsStateWithLifecycle()
    var browseCached by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(state) {
        if (state == SessionState.SignedOut) browseCached = false
    }
    when {
        updateRequired && !browseCached -> UpdateRequiredScreen(
            currentVersion = BuildConfig.VERSION_NAME,
            onUpdate = { openAppUpdate(context) },
            onViewCached = if (state == SessionState.SignedIn) ({ browseCached = true }) else null,
            onStopSharing = if (state == SessionState.SignedIn) onStopSharing else null,
            onLogout = if (state == SessionState.SignedIn) onLogout else null,
        )
        state == SessionState.Restoring ->
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        state == SessionState.Unavailable -> SessionUnavailableScreen(onRetry)
        state == SessionState.SignOutFailed -> SessionUnavailableScreen(
            onRetry,
            message = stringResource(R.string.navigation_session_delete_failed),
        )
        else -> SessionNavHost(state == SessionState.SignedIn, pendingInvites)
    }
}

@Composable
private fun SessionNavHost(isAuthenticated: Boolean, pendingInvites: PendingInviteStore) {
    key(isAuthenticated) {
        val nav = rememberNavController()
        NavHost(navController = nav, startDestination = if (isAuthenticated) "home" else "login") {
            if (isAuthenticated) {
                composable("home") { ConnectNavHost(pendingInvites) }
            } else {
                composable("login") { entry ->
                    val vm: LoginViewModel = hiltViewModel()
                    // Hilt gives LoginViewModel its own SavedStateHandle, not the entry's one,
                    // so the email set by Register is handed over here, once.
                    val registeredEmail by entry.savedStateHandle
                        .getStateFlow<String?>(REGISTERED_EMAIL, null)
                        .collectAsStateWithLifecycle()
                    LaunchedEffect(registeredEmail) {
                        registeredEmail?.let {
                            vm.updateEmail(it)
                            entry.savedStateHandle.remove<String>(REGISTERED_EMAIL)
                        }
                    }
                    LoginScreen(vm, onSignUp = { nav.navigate("register") { launchSingleTop = true } })
                }
                composable("register") {
                    val vm: RegisterViewModel = hiltViewModel()
                    val toast = LocalAppToastState.current
                    val accountCreated = stringResource(R.string.navigation_account_created)
                    RegisterScreen(
                        vm,
                        onBack = { nav.popBackStack() },
                        onRegistered = { email ->
                            nav.previousBackStackEntry?.savedStateHandle?.set(REGISTERED_EMAIL, email)
                            nav.popBackStack()
                            toast.show(accountCreated, type = AppToastType.Success)
                        },
                    )
                }
            }
        }
    }
}
