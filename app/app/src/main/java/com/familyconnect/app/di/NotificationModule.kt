package com.familyconnect.app.di

import com.familyconnect.app.api.notifications.NotificationsApi
import com.familyconnect.app.api.notifications.NotificationsApiImpl
import com.familyconnect.app.repository.notificationrepository.NotificationRepository
import com.familyconnect.app.repository.notificationrepository.NotificationRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationModule {
    @Binds
    abstract fun notificationsApi(impl: NotificationsApiImpl): NotificationsApi

    @Binds
    abstract fun notificationRepository(impl: NotificationRepositoryImpl): NotificationRepository
}
