package com.familyconnect.app.di

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.chat.ChatApiImpl
import com.familyconnect.app.core.outbox.OutboxHandler
import com.familyconnect.app.repository.chatrepository.ChatMessageHandler
import com.familyconnect.app.repository.chatrepository.ChatOutbox
import com.familyconnect.app.repository.chatrepository.ChatOutboxImpl
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.chatrepository.ChatRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class ChatModule {
    @Binds
    abstract fun chatApi(impl: ChatApiImpl): ChatApi

    @Binds
    abstract fun chatRepository(impl: ChatRepositoryImpl): ChatRepository

    @Binds
    internal abstract fun chatOutbox(impl: ChatOutboxImpl): ChatOutbox

    @Binds
    @IntoSet
    internal abstract fun chatMessageHandler(impl: ChatMessageHandler): OutboxHandler
}
