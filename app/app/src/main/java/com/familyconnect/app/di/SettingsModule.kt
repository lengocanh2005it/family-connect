package com.familyconnect.app.di

import com.familyconnect.app.api.profile.SettingsRepository
import com.familyconnect.app.api.profile.RetrofitSettingsRepository
import com.familyconnect.app.ui.settings.LocalSettingsStore
import com.familyconnect.app.ui.settings.SettingsStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface SettingsModule {
    @Binds fun settingsRepository(implementation: RetrofitSettingsRepository): SettingsRepository
    @Binds fun settingsStore(implementation: LocalSettingsStore): SettingsStore
}
