package com.familyconnect.app.di

import com.familyconnect.app.core.device.AndroidConnectivityMonitor
import com.familyconnect.app.core.device.AndroidLocationPermissionProvider
import com.familyconnect.app.core.device.AndroidLocationServicesMonitor
import com.familyconnect.app.core.device.ConnectivityMonitor
import com.familyconnect.app.core.device.LocationPermissionProvider
import com.familyconnect.app.core.device.LocationServicesMonitor
import com.familyconnect.app.core.location.CurrentLocationSource
import com.familyconnect.app.core.location.FusedLocationSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Device context (permission, location setting, network) behind interfaces so ViewModels can be tested with fakes. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class DeviceModule {
    @Binds
    abstract fun bindLocationPermission(provider: AndroidLocationPermissionProvider): LocationPermissionProvider

    @Binds
    abstract fun bindLocationServices(monitor: AndroidLocationServicesMonitor): LocationServicesMonitor

    @Binds
    abstract fun bindConnectivity(monitor: AndroidConnectivityMonitor): ConnectivityMonitor

    @Binds
    abstract fun bindCurrentLocation(source: FusedLocationSource): CurrentLocationSource
}
