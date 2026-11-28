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

    override suspend fun register(email: String, password: String, displayName: String): ApiResult<RegisteredProfile> =
        error("Registration is not used by these tests")

    override suspend fun signIn(email: String, password: String): ApiResult<Unit> {
        signInCalls++
        this.email = email
        this.password = password
        return login()
    }

    override fun signOut() { signOutCalls++ }
}
