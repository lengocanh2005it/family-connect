package com.familyconnect.app.di

import com.familyconnect.app.repository.inviterepository.InviteRepository
import com.familyconnect.app.repository.inviterepository.InviteRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class InviteModule {
    @Binds
    abstract fun bindRepository(repository: InviteRepositoryImpl): InviteRepository
}
