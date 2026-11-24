package com.familyconnect.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.auth.AuthSession
import com.familyconnect.app.core.ui.FamilyConnectTheme
import com.familyconnect.app.common.components.AppToastContainer
import com.familyconnect.app.navigation.AppNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var authSession: AuthSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
        )
        setContent {
            val isAuthenticated by authSession.isAuthenticated.collectAsStateWithLifecycle()
            FamilyConnectTheme {
                AppToastContainer {
                    AppNavHost(
                        isAuthenticated = isAuthenticated,
                        onSignIn = authSession::onSignInSucceeded,
                    )
                }
            }
        }
    }
}
