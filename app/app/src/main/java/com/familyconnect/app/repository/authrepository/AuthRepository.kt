package com.familyconnect.app.repository.authrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.RegisteredProfile

interface AuthRepository {
    suspend fun register(email: String, password: String, displayName: String): ApiResult<RegisteredProfile>
    suspend fun signIn(email: String, password: String): ApiResult<Unit>

    fun signOut()
}
