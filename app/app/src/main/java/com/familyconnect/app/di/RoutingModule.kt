package com.familyconnect.app.di

import com.familyconnect.app.api.routing.OsrmService
import com.familyconnect.app.repository.routerepository.RouteRepository
import com.familyconnect.app.repository.routerepository.RouteRepositoryImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
internal object RoutingModule {
    @Provides
    @Singleton
    @OsrmApi
    fun osrmRetrofit(@PublicApi client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl("https://router.project-osrm.org/")
        .client(
            client.newBuilder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .build(),
        )
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides
    @Singleton
    fun osrmService(@OsrmApi retrofit: Retrofit): OsrmService = retrofit.create(OsrmService::class.java)

    @Provides
    fun routeRepository(impl: RouteRepositoryImpl): RouteRepository = impl
}
