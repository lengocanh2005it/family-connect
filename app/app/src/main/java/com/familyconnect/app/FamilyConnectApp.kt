package com.familyconnect.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.familyconnect.app.core.outbox.OutboxScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FamilyConnectApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject internal lateinit var outbox: OutboxScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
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
        outbox.schedule()
    }
}
