package com.familyconnect.app.api.moments

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Streaming

internal interface MediaService {
    @Streaming
    @GET("v1/media/{id}")
    suspend fun download(@Path("id") mediaId: String): Response<ResponseBody>
}
