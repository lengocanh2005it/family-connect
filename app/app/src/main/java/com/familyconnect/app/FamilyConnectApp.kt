package com.familyconnect.app

import android.app.Application
import com.familyconnect.app.core.realtime.RealtimeLifecycle
import com.familyconnect.app.repository.chatrepository.ChatSessionCleanup
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FamilyConnectApp : Application() {
    @Inject lateinit var realtime: RealtimeLifecycle
    @Inject lateinit var chatCleanup: ChatSessionCleanup

    override fun onCreate() {
        super.onCreate()
        realtime.start()
        chatCleanup.start()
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
