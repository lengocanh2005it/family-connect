package com.familyconnect.app.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.familyconnect.app.core.lifecycle.AppForegroundTracker
import com.familyconnect.app.core.location.ShareUpdateLoop
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SignOutResult
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.navigation.AppNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var authSession: AuthSession
    @Inject internal lateinit var shareUpdates: ShareUpdateLoop
    @Inject internal lateinit var foreground: AppForegroundTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
        )
        // F07: the only activity, so STARTED means the app is visible. Updates pause in the background.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                foreground.onForeground()
                try {
                    shareUpdates.run()
                } finally {
                    foreground.onBackground()
                }
            }
        }
        setContent {
            val sessionState by authSession.state.collectAsStateWithLifecycle()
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
