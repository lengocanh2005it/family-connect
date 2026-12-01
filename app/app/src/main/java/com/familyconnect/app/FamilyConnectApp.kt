package com.familyconnect.app

import android.app.Application
import androidx.work.Configuration
import com.familyconnect.app.core.database.CachePurge
import com.familyconnect.app.core.outbox.OutboxWorkerFactory
import com.familyconnect.app.core.realtime.RealtimeLifecycle
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FamilyConnectApp : Application(), Configuration.Provider {
    @Inject lateinit var realtime: RealtimeLifecycle
    @Inject lateinit var cachePurge: CachePurge
    @Inject lateinit var outboxWorkers: OutboxWorkerFactory

    /** WorkManager starts on demand with this configuration (its startup initializer is removed in the manifest). */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(outboxWorkers).build()

    override fun onCreate() {
        super.onCreate()
        realtime.start()
        cachePurge.start()
        org.maplibre.android.MapLibre.getInstance(this)
        org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(
            okhttp3.OkHttpClient.Builder()
                .cache(okhttp3.Cache(java.io.File(cacheDir, "map-tiles"), 64L * 1024 * 1024))
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder()
                        .header("User-Agent", "FamilyConnect/${BuildConfig.VERSION_NAME} (com.familyconnect.app; https://github.com/lengocanh2005it/family-connect)")
                        .build())
                }.build(),
        )
    }
}
