package com.familyconnect.app.repository.authrepository

import com.familyconnect.app.api.auth.AuthApi
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.dto.RegisterRequest
import javax.inject.Inject

class AuthRepositoryImpl @Inject constructor(
    private val api: AuthApi,
    private val session: AuthSession,
) : AuthRepository {
    override suspend fun register(email: String, password: String, displayName: String) =
        api.register(RegisterRequest(email, password, displayName))

    override suspend fun signIn(email: String, password: String) = session.signIn(email, password)

    override fun signOut() {
        session.signOut()
    }
}
