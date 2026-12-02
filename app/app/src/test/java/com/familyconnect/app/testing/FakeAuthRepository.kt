package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.RegisteredProfile
import com.familyconnect.app.repository.authrepository.AuthRepository

class FakeAuthRepository : AuthRepository {
    var signInCalls = 0
    var signOutCalls = 0
    var email: String? = null
    var password: String? = null
    var login: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    var registerCalls = 0
    var displayName: String? = null
    var registration: suspend () -> ApiResult<RegisteredProfile> = { ApiResult.Success(RegisteredProfile("profile-id")) }

    override suspend fun register(email: String, password: String, displayName: String): ApiResult<RegisteredProfile> {
        registerCalls++
        this.email = email
        this.password = password
        this.displayName = displayName
        return registration()
    }

    override suspend fun signIn(email: String, password: String): ApiResult<Unit> {
        signInCalls++
        this.email = email
        this.password = password
        return login()
    }

    override fun signOut() { signOutCalls++ }
}
