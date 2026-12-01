package com.familyconnect.app.di

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.AppUpdateInterceptor
import com.familyconnect.app.core.network.BearerAuthenticator
import com.familyconnect.app.core.network.ClientHeadersInterceptor
import com.familyconnect.app.api.health.HealthApi
import com.familyconnect.app.api.health.HealthApiImpl
import com.familyconnect.app.core.update.AppUpdateGate
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun json(): Json = Json { ignoreUnknownKeys = true }

    @Provides
    @Singleton
    @PublicApi
    fun publicClient(updateGate: AppUpdateGate, json: Json): OkHttpClient = baseClient(updateGate, json).build()

    @Provides
    @Singleton
    @AuthenticatedApi
    fun authenticatedClient(tokens: AccessTokenProvider, updateGate: AppUpdateGate, json: Json): OkHttpClient {
        val bearer = BearerAuthenticator(tokens, BuildConfig.API_BASE_URL.toHttpUrl())
        return baseClient(updateGate, json).addInterceptor(bearer).authenticator(bearer).build()
    }

    @Provides
    @Singleton
    @PublicApi
    fun publicRetrofit(@PublicApi client: OkHttpClient, json: Json): Retrofit = retrofit(client, json)

    @Provides
    @Singleton
    @AuthenticatedApi
    fun authenticatedRetrofit(@AuthenticatedApi client: OkHttpClient, json: Json): Retrofit = retrofit(client, json)

    @Provides
    fun healthApi(impl: HealthApiImpl): HealthApi = impl

    private fun baseClient(updateGate: AppUpdateGate, json: Json): OkHttpClient.Builder = OkHttpClient.Builder().apply {
        addInterceptor(ClientHeadersInterceptor(BuildConfig.VERSION_NAME))
        addInterceptor(AppUpdateInterceptor(updateGate, json))
        if (BuildConfig.DEBUG) {
            addInterceptor(
                HttpLoggingInterceptor()
                    .setLevel(HttpLoggingInterceptor.Level.BASIC)
                    .apply { redactHeader("Authorization") },
            )
        }
    }

    private fun retrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
