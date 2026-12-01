package com.familyconnect.app.di

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.chat.ChatApiImpl
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.chatrepository.ChatRepositoryImpl
import com.familyconnect.app.repository.chatrepository.ChatSessionCleanup
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

@Module
@InstallIn(SingletonComponent::class)
abstract class ChatModule {
    @Binds
    abstract fun chatApi(impl: ChatApiImpl): ChatApi

    @Binds
    abstract fun chatRepository(impl: ChatRepositoryImpl): ChatRepository

    companion object {
        @Provides
        @Singleton
        fun chatSessionCleanup(
            repository: ChatRepositoryImpl,
            session: AuthSession,
            @SessionScope scope: CoroutineScope,
        ): ChatSessionCleanup = ChatSessionCleanup(repository, session.state, scope)
    }
}
