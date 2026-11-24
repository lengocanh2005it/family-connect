package com.familyconnect.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.familyconnect.app.home.HomeScreen
import com.familyconnect.app.auth.LoginScreen

@Composable
fun AppNavHost(isAuthenticated: Boolean, onSignIn: () -> Unit) {
    // Recreate the controller so a session change discards the previous back stack.
    key(isAuthenticated) {
        val nav = rememberNavController()
        NavHost(navController = nav, startDestination = if (isAuthenticated) "home" else "login") {
            if (isAuthenticated) {
                composable("home") { HomeScreen() }
            } else {
                composable("login") { LoginScreen(onSignIn = onSignIn) }
            }
        }
    }
}
