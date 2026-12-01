package com.familyconnect.app.di

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.api.family.FamilyApiImpl
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepositoryImpl
import com.familyconnect.app.repository.familyrepository.FamilyRepository
import com.familyconnect.app.repository.familyrepository.FamilyRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class FamilyMapModule {
    @Binds
    abstract fun bindFamilyApi(api: FamilyApiImpl): FamilyApi

    @Binds
    abstract fun bindRepository(repository: FamilyMapRepositoryImpl): FamilyMapRepository

    @Binds
    abstract fun bindFamilyRepository(repository: FamilyRepositoryImpl): FamilyRepository
}
