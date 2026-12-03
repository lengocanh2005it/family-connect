package com.familyconnect.app.di

import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.moments.MomentUploadRepositoryImpl
import com.familyconnect.app.api.moments.MediaService
import com.familyconnect.app.api.moments.MomentsService
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.location.FusedLocationFixSource
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.AuthenticatedMediaImageLoader
import com.familyconnect.app.core.media.CacheCapturePhotoStore
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.media.JpegUploadPhotoEncoder
import com.familyconnect.app.core.media.MediaImageLoader
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
internal interface MomentsModule {
    @Binds fun momentsRepository(implementation: MomentsRepositoryImpl): MomentsRepository
    @Binds fun capturePhotoStore(implementation: CacheCapturePhotoStore): CapturePhotoStore
    @Binds fun locationFixSource(implementation: FusedLocationFixSource): LocationFixSource
    @Binds fun uploadPhotoEncoder(implementation: JpegUploadPhotoEncoder): UploadPhotoEncoder
    @Binds fun mediaImageLoader(implementation: AuthenticatedMediaImageLoader): MediaImageLoader
    @Binds fun momentUploadRepository(implementation: MomentUploadRepositoryImpl): MomentUploadRepository

    companion object {
        @Provides
        fun momentsService(@AuthenticatedApi retrofit: Retrofit): MomentsService = retrofit.create(MomentsService::class.java)

        @Provides
        fun profileService(@AuthenticatedApi retrofit: Retrofit): ProfileService = retrofit.create(ProfileService::class.java)

        @Provides
        fun mediaService(@AuthenticatedApi retrofit: Retrofit): MediaService = retrofit.create(MediaService::class.java)
    }
}
