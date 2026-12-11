package com.familyconnect.app.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.realtime.RealtimeClient
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SignOutResult
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.navigation.AppNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var authSession: AuthSession
    @Inject internal lateinit var moments: MomentsRepository
    @Inject internal lateinit var realtime: RealtimeClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
        )
        setContent {
            val sessionState by authSession.state.collectAsStateWithLifecycle()
            if (sessionState == SessionState.SignedIn) {
                DisposableEffect(Unit) {
                    onDispose {
                        if (!isChangingConfigurations) {
                            moments.clear()
                        }
                    }
                }
            }
            val signOutResult by authSession.signOutResult.collectAsStateWithLifecycle()
            FamilyConnectTheme {
                AppToastContainer {
                    SignOutResultToast(signOutResult, onShown = authSession::signOutResultShown)
                    AppNavHost(
                        state = sessionState,
                        onRetry = { authSession.retryRestore() },
                    )
                }
            }
        }
    }

    // The realtime socket is open only while the app is on screen; reconnecting on return sends
    // "ready", and open screens refetch on it. A rotation keeps the socket.
    override fun onStart() {
        super.onStart()
        realtime.setForeground(true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) realtime.setForeground(false)
    }
}

@Composable
private fun SignOutResultToast(result: SignOutResult?, onShown: () -> Unit) {
    val toast = LocalAppToastState.current
    LaunchedEffect(result) {
        when (result) {
            null -> return@LaunchedEffect
            SignOutResult.Completed -> toast.show("You have signed out.", type = AppToastType.Success)
            SignOutResult.ServerUnconfirmed -> toast.show(
                "Signed out on this phone. The server could not be reached to end the session yet.",
                type = AppToastType.Warning,
            )
            SignOutResult.LocalClearFailed -> toast.show(
                "Cannot delete the saved session. Tap Try again to finish signing out.",
                type = AppToastType.Error,
            )
        }
        onShown()
    }
}
