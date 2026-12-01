package com.familyconnect.app.core.device

import kotlinx.coroutines.flow.Flow

/** The location permission this app holds right now. Background location is never requested (F04). */
internal enum class LocationPermissionLevel { PRECISE, APPROXIMATE, DENIED }

/** [online]: the default network has internet. [airplaneMode]: the system airplane switch is on (Wi-Fi may still work). */
internal data class Connectivity(val online: Boolean, val airplaneMode: Boolean)

/**
 * Reads the location permission. Android has no callback when the user changes it in system settings,
 * so callers read it again whenever the app resumes.
 */
internal interface LocationPermissionProvider {
    fun current(): LocationPermissionLevel
}

/** Emits whether the system Location setting (GPS / location services) is on, and every change after that. */
internal interface LocationServicesMonitor {
    val enabled: Flow<Boolean>
}

/** Emits the current [Connectivity] and every change after that. */
internal interface ConnectivityMonitor {
    val state: Flow<Connectivity>
}
