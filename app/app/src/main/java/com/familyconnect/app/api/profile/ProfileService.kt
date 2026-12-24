package com.familyconnect.app.api.profile

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET

@Serializable
internal data class OwnProfileDto(val id: String, val email: String? = null, val displayName: String? = null, val avatarVersion: String? = null)

internal interface ProfileService {
    @GET("v1/me")
    suspend fun me(): Response<OwnProfileDto>
}
