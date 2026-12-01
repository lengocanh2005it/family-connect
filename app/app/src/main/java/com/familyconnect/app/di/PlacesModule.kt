package com.familyconnect.app.di

import com.familyconnect.app.api.places.PlacesApi
import com.familyconnect.app.api.places.PlacesApiImpl
import com.familyconnect.app.repository.placesrepository.PlacesRepository
import com.familyconnect.app.repository.placesrepository.PlacesRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlacesModule {
    @Binds
    abstract fun placesApi(impl: PlacesApiImpl): PlacesApi

    @Binds
    abstract fun placesRepository(impl: PlacesRepositoryImpl): PlacesRepository
}
