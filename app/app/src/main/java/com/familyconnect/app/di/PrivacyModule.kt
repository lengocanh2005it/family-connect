package com.familyconnect.app.di

import com.familyconnect.app.api.privacy.PrivacyApi
import com.familyconnect.app.api.privacy.PrivacyApiImpl
import com.familyconnect.app.repository.privacyrepository.PrivacyRepository
import com.familyconnect.app.repository.privacyrepository.PrivacyRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

/** Settings and privacy (F22). `FamilyApi` comes from [FamilyMapModule]. */
@Module
@InstallIn(ViewModelComponent::class)
internal abstract class PrivacyModule {
    @Binds
    abstract fun bindPrivacyApi(api: PrivacyApiImpl): PrivacyApi

    @Binds
    abstract fun bindPrivacyRepository(repository: PrivacyRepositoryImpl): PrivacyRepository
}
