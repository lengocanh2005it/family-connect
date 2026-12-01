package com.familyconnect.app.di

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.repository.inviterepository.InviteRepository
import com.familyconnect.app.repository.inviterepository.InviteRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import java.net.URI

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class InviteModule {
    @Binds
    abstract fun bindRepository(repository: InviteRepositoryImpl): InviteRepository

    companion object {
        /** Invite links use the host of the configured API base URL (port dropped, always https). */
        @Provides
        fun inviteQrPayload(): InviteQrPayload = InviteQrPayload(URI(BuildConfig.API_BASE_URL).host)
    }
}
