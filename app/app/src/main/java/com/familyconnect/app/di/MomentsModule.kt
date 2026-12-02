package com.familyconnect.app.di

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
}
