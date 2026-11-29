package com.familyconnect.app.di

import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepositoryImpl
import com.familyconnect.app.ui.home.share.DeviceZoneClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import java.time.Clock
import java.time.ZoneId

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class ShareLocationModule {
    @Binds
    abstract fun bindConnectedMembers(repository: ConnectedMembersRepositoryImpl): ConnectedMembersRepository

    companion object {
        @Provides
        @DeviceZoneClock
        fun deviceZoneClock(clock: Clock): Clock = clock.withZone(ZoneId.systemDefault())
    }
}

