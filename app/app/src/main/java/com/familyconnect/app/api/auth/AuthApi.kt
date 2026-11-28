package com.familyconnect.app.api.auth

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.AuthTokensResponse
import com.familyconnect.app.dto.LoginRequest
import com.familyconnect.app.dto.RegisterRequest
import com.familyconnect.app.dto.RegisteredProfile

interface AuthApi {
    suspend fun register(request: RegisterRequest): ApiResult<RegisteredProfile>
    suspend fun login(request: LoginRequest): ApiResult<AuthTokensResponse>
    suspend fun refresh(refreshToken: String): ApiResult<AuthTokensResponse>
    suspend fun logout(refreshToken: String): ApiResult<Unit>
}
