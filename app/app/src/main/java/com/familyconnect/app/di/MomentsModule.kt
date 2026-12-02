package com.familyconnect.app.di

import com.familyconnect.app.core.location.FusedLocationFixSource
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.CacheCapturePhotoStore
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.repository.momentsrepository.InMemoryMomentsRepository
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface MomentsModule {
    @Binds fun momentsRepository(implementation: InMemoryMomentsRepository): MomentsRepository
    @Binds fun capturePhotoStore(implementation: CacheCapturePhotoStore): CapturePhotoStore
    @Binds fun locationFixSource(implementation: FusedLocationFixSource): LocationFixSource
}
