package com.familyconnect.app.di

import com.familyconnect.app.repository.familyrepository.FamilyLocalData
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/** Declares the set so it injects as empty until a feature contributes a [FamilyLocalData]. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class FamilyLocalDataModule {
    @Multibinds
    abstract fun familyLocalData(): Set<FamilyLocalData>
}
