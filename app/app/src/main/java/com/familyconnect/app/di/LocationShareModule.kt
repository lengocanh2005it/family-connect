package com.familyconnect.app.di

import com.familyconnect.app.api.location.LocationShareRepository
import com.familyconnect.app.api.location.RetrofitLocationShareRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface LocationShareModule {
    @Binds fun locationShareRepository(implementation: RetrofitLocationShareRepository): LocationShareRepository
}
