package com.familyconnect.app.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Set by the network layer when any response is `426 APP_UPDATE_REQUIRED`.
 * In-memory only: process death resets it, and the next business call after a
 * restart re-trips it immediately (session restore uses the exempt refresh).
 */
@Singleton
class AppUpdateRequiredState @Inject constructor() {
    private val _required = MutableStateFlow(false)
    val required = _required.asStateFlow()

    fun markRequired() {
        _required.value = true
    }
}
