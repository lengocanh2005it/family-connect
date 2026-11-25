package com.familyconnect.app.core.network

import com.familyconnect.app.model.HealthResponse
import retrofit2.http.GET

interface HealthApi {
    @GET("health")
    suspend fun health(): HealthResponse
}
