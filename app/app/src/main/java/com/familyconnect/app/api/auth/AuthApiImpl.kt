package com.familyconnect.app.api.auth

import com.familyconnect.app.di.PublicApi
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.dto.AuthTokensResponse
import com.familyconnect.app.dto.LoginRequest
import com.familyconnect.app.dto.RefreshTokenRequest
import com.familyconnect.app.dto.RegisterRequest
import com.familyconnect.app.dto.RegisteredProfile
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST

internal interface AuthService {
    @POST("v1/auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<RegisteredProfile>

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<AuthTokensResponse>

    @POST("v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshTokenRequest): Response<AuthTokensResponse>

    @POST("v1/auth/logout")
    suspend fun logout(@Body body: RefreshTokenRequest): Response<Unit>
}

class AuthApiImpl @Inject constructor(
    @PublicApi retrofit: Retrofit,
    private val json: Json,
) : AuthApi {
    private val service = retrofit.create(AuthService::class.java)

    override suspend fun register(request: RegisterRequest) = json.apiCall { service.register(request) }

    override suspend fun login(request: LoginRequest) = json.apiCall { service.login(request) }

    override suspend fun refresh(refreshToken: String) =
        json.apiCall { service.refresh(RefreshTokenRequest(refreshToken)) }

    override suspend fun logout(refreshToken: String) =
        json.apiCall(empty = Unit) { service.logout(RefreshTokenRequest(refreshToken)) }
}
