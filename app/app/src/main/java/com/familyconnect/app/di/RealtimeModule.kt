package com.familyconnect.app.di

import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.realtime.RealtimeClient
import com.familyconnect.app.core.realtime.RealtimeEvents
import com.familyconnect.app.core.realtime.RealtimeLifecycle
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object RealtimeModule {
    @Provides
    @Singleton
    fun realtimeClient(
        @PublicApi client: OkHttpClient,
        tokens: AccessTokenProvider,
        @SessionScope scope: CoroutineScope,
    ): RealtimeClient = RealtimeClient(
        http = client.newBuilder().pingInterval(30, TimeUnit.SECONDS).build(),
        url = BuildConfig.API_BASE_URL.toHttpUrl().resolve("v1/realtime")!!,
        tokens = tokens,
        scope = scope,
        log = { Log.w("Realtime", it) },
    )

    @Provides
    fun realtimeEvents(client: RealtimeClient): RealtimeEvents = client

    @Provides
    @Singleton
    fun realtimeLifecycle(
        client: RealtimeClient,
        session: AuthSession,
        @SessionScope scope: CoroutineScope,
    ): RealtimeLifecycle = RealtimeLifecycle(
        connection = client,
        signedIn = session.state.map { it == SessionState.SignedIn },
        foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) },
        scope = scope,
    )
}
