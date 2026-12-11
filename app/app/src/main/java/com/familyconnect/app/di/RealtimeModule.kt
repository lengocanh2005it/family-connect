package com.familyconnect.app.di

import android.os.SystemClock
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.core.realtime.OkHttpRealtimeConnector
import com.familyconnect.app.core.realtime.RealtimeClient
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.core.session.AuthSession
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
internal object RealtimeModule {
    /** Pings keep proxies from closing an idle socket and reveal a dead one (realtime contract: about 30 s). */
    private const val PING_INTERVAL_SECONDS = 30L

    @Provides
    @Singleton
    fun realtimeClient(
        session: AuthSession,
        // The public client: the socket sets its own Authorization header, and a refused handshake is
        // handled by RealtimeClient, not by the REST authenticator.
        @PublicApi http: OkHttpClient,
        @SessionScope scope: CoroutineScope,
    ): RealtimeClient = RealtimeClient(
        session = session.state,
        tokens = session,
        connector = OkHttpRealtimeConnector(
            http.newBuilder().pingInterval(PING_INTERVAL_SECONDS, TimeUnit.SECONDS).build(),
            BuildConfig.API_BASE_URL.toHttpUrl(),
        ),
        scope = scope,
        now = SystemClock::elapsedRealtime,
        jitter = Random.Default::nextDouble,
    )

    @Provides
    fun realtimeHints(client: RealtimeClient): RealtimeHints = client
}
