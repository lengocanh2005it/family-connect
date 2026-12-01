package com.familyconnect.app.di

import com.familyconnect.app.core.device.AndroidBatteryReader
import com.familyconnect.app.core.device.BatteryReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class ContextModule {
    @Binds
    abstract fun bindBattery(reader: AndroidBatteryReader): BatteryReader
}
