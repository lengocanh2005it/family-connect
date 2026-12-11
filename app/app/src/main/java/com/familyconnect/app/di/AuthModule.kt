package com.familyconnect.app.di

import com.familyconnect.app.api.auth.AuthApi
import com.familyconnect.app.api.auth.AuthApiImpl
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStoreImpl
import com.familyconnect.app.core.session.tokenstore.TokenStore
import com.familyconnect.app.core.session.tokenstore.TokenStoreImpl
import com.familyconnect.app.repository.authrepository.AuthRepository
import com.familyconnect.app.repository.authrepository.AuthRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {
    @Binds
    abstract fun authApi(impl: AuthApiImpl): AuthApi

    @Binds
    abstract fun tokenStore(impl: TokenStoreImpl): TokenStore

    @Binds
    abstract fun pendingInviteStore(impl: PendingInviteStoreImpl): PendingInviteStore

    @Binds
    abstract fun authRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    abstract fun accessTokenProvider(session: AuthSession): AccessTokenProvider

    companion object {
        @Provides
        @Singleton
        fun clock(): Clock = Clock.systemUTC()

        @Provides
        @Singleton
        @SessionScope
        fun sessionScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
