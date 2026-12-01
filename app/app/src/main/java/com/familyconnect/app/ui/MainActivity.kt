package com.familyconnect.app.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SignOutResult
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.family.join.PendingInviteLink
import com.familyconnect.app.ui.navigation.AppNavHost
import com.familyconnect.app.ui.update.AppUpdateHost
import com.familyconnect.app.ui.update.AppUpdateViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var authSession: AuthSession
    @Inject internal lateinit var pendingInviteLink: PendingInviteLink
    private val appUpdate: AppUpdateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh launch: after a configuration change the same link must not reopen the join screen.
        if (savedInstanceState == null) pendingInviteLink.offer(intent?.dataString)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
        )
        setContent {
            val sessionState by authSession.state.collectAsStateWithLifecycle()
            val signOutResult by authSession.signOutResult.collectAsStateWithLifecycle()
            FamilyConnectTheme {
                AppUpdateHost(appUpdate) {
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

    /** An invite link opened while the app is already running (`singleTop`). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingInviteLink.offer(intent.dataString)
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
