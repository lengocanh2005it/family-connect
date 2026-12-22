package com.familyconnect.app.di

import com.familyconnect.app.api.location.LocationShareRepository
import com.familyconnect.app.api.location.PlacesRepository
import com.familyconnect.app.api.location.RetrofitPlacesRepository
import com.familyconnect.app.api.location.RetrofitLocationShareRepository
import com.familyconnect.app.core.location.AdaptiveUpdatePolicy
import com.familyconnect.app.core.location.AndroidBatteryLevelSource
import com.familyconnect.app.core.location.BatteryLevelSource
import com.familyconnect.app.core.location.FileUpdateSendLog
import com.familyconnect.app.core.location.FusedMovementObservationSource
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.MovementObservationSource
import com.familyconnect.app.core.location.ProfileSharingControls
import com.familyconnect.app.core.location.UpdatePolicy
import com.familyconnect.app.core.location.UpdateSendLog
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface LocationShareModule {
    @Binds fun placesRepository(implementation: RetrofitPlacesRepository): PlacesRepository
    @Binds fun profileSharingControls(implementation: LocationSharingController): ProfileSharingControls
    @Binds fun locationShareRepository(implementation: RetrofitLocationShareRepository): LocationShareRepository
    @Binds fun updatePolicy(implementation: AdaptiveUpdatePolicy): UpdatePolicy
    @Binds fun batteryLevelSource(implementation: AndroidBatteryLevelSource): BatteryLevelSource
    @Binds fun updateSendLog(implementation: FileUpdateSendLog): UpdateSendLog
    @Binds fun movementObservationSource(implementation: FusedMovementObservationSource): MovementObservationSource
}
