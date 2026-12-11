package com.familyconnect.app.di

import com.familyconnect.app.api.notifications.NotificationsRepository
import com.familyconnect.app.api.notifications.RetrofitNotificationsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface NotificationsModule {
    @Binds fun notificationsRepository(implementation: RetrofitNotificationsRepository): NotificationsRepository
}
