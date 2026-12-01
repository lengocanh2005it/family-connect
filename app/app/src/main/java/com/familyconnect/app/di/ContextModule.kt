package com.familyconnect.app.di

import com.familyconnect.app.core.device.AndroidBatteryReader
import com.familyconnect.app.core.device.BatteryReader
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.location.UpdatePolicy
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class ContextModule {
    @Binds
    abstract fun bindBattery(reader: AndroidBatteryReader): BatteryReader

    companion object {
        /** Swap for the adaptive policy (W3-T7) here; nothing else changes. */
        @Provides
        fun updatePolicy(): UpdatePolicy = FixedUpdatePolicy
    }
}
