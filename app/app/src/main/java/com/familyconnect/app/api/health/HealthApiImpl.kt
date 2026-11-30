package com.familyconnect.app.api.health

import com.familyconnect.app.di.PublicApi
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.dto.HealthResponse
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET

internal interface HealthService {
    @GET("health")
    suspend fun health(): Response<HealthResponse>
}

class HealthApiImpl @Inject constructor(
    @PublicApi retrofit: Retrofit,
    private val json: Json,
) : HealthApi {
    private val service = retrofit.create(HealthService::class.java)
    override suspend fun check() = json.apiCall { service.health() }
}
