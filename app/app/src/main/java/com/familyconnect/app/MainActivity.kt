package com.familyconnect.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.familyconnect.app.core.ui.FamilyConnectTheme
import com.familyconnect.app.common.components.AppToastContainer
import com.familyconnect.app.navigation.AppNavHost
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FamilyConnectTheme { AppToastContainer { AppNavHost() } } }
    }
}
