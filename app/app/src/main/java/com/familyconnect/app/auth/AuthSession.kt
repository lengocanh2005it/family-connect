package com.familyconnect.app.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthSession @Inject constructor() {
    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated = _isAuthenticated.asStateFlow()

    // In-memory until the auth feature adds server login and secure session restoration.
    fun onSignInSucceeded() {
        _isAuthenticated.value = true
    }

    fun signOut() {
        _isAuthenticated.value = false
    }
}
