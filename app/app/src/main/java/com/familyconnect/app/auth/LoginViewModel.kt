package com.familyconnect.app.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class LoginViewModel @Inject constructor(private val savedState: SavedStateHandle) : ViewModel() {
    val email = savedState.getStateFlow("email", "")
    var password by mutableStateOf("")
        private set

    fun updateEmail(value: String) { savedState["email"] = value }
    fun updatePassword(value: String) { password = value }
}
