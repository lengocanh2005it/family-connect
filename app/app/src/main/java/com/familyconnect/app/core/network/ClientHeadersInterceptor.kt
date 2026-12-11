package com.familyconnect.app.core.network

import okhttp3.Interceptor
import okhttp3.Response

class ClientHeadersInterceptor(
    private val appVersion: String,
    private val updateRequiredState: AppUpdateRequiredState,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(
            chain.request().newBuilder()
                .header("X-Client-Platform", "android")
                .header("X-Client-Version", appVersion)
                .build(),
        )
        if (response.code == 426) {
            updateRequiredState.markRequired()
        }
        return response
    }
}
