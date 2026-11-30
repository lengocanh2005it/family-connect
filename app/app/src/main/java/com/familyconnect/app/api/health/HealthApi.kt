package com.familyconnect.app.api.health

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.HealthResponse

interface HealthApi {
    suspend fun check(): ApiResult<HealthResponse>
}
