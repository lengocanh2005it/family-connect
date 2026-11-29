package com.familyconnect.app.di

import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class FamilyMapModule {
    @Binds
    abstract fun bindRepository(repository: FamilyMapRepositoryImpl): FamilyMapRepository
}
