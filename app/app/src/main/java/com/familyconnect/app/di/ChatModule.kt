package com.familyconnect.app.di

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.chat.ChatApiImpl
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.chatrepository.ChatRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ChatModule {
    @Binds
    abstract fun chatApi(impl: ChatApiImpl): ChatApi

    @Binds
    abstract fun chatRepository(impl: ChatRepositoryImpl): ChatRepository
}
