package com.familyconnect.app.core.device

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal class AndroidLocationPermissionProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationPermissionProvider {
    override fun current(): LocationPermissionLevel = when {
        granted(Manifest.permission.ACCESS_FINE_LOCATION) -> LocationPermissionLevel.PRECISE
        granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationPermissionLevel.APPROXIMATE
        else -> LocationPermissionLevel.DENIED
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

@Singleton
internal class AndroidLocationServicesMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationServicesMonitor {
    private val manager = context.getSystemService(LocationManager::class.java)

    override val enabled: Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(isOn())
            }
        }
        val filter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        trySend(isOn())
        // System broadcasts still reach a not-exported receiver.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    private fun isOn(): Boolean = manager != null && LocationManagerCompat.isLocationEnabled(manager)
}

@Singleton
internal class AndroidConnectivityMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : ConnectivityMonitor {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    override val state: Flow<Connectivity> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(Connectivity(online = hasInternet(manager.getNetworkCapabilities(network)), airplaneMode()))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(Connectivity(online = hasInternet(capabilities), airplaneMode()))
            }

            // The lost network can still be reported as active for a moment, so do not read it back.
            override fun onLost(network: Network) {
                trySend(Connectivity(online = false, airplaneMode()))
            }
        }
        trySend(Connectivity(online = hasInternet(manager.getNetworkCapabilities(manager.activeNetwork)), airplaneMode()))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun hasInternet(capabilities: NetworkCapabilities?): Boolean =
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun airplaneMode(): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
}
