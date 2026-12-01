package com.familyconnect.app.di

import com.familyconnect.app.core.location.CurrentLocation
import com.familyconnect.app.core.location.FusedCurrentLocation
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LocationModule {
    @Binds
    abstract fun currentLocation(impl: FusedCurrentLocation): CurrentLocation
}
