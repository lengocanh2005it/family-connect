package com.familyconnect.app.di

import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.api.moments.MomentsApiImpl
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class MomentsModule {
    @Binds
    abstract fun momentsApi(impl: MomentsApiImpl): MomentsApi

    @Binds
    abstract fun momentsRepository(impl: MomentsRepositoryImpl): MomentsRepository
}
