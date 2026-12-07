package com.familyconnect.app.di

import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.RetrofitChatRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface ChatModule {
    @Binds fun chatRepository(implementation: RetrofitChatRepository): ChatRepository
}
