package com.familyconnect.app.core.network

import com.familyconnect.app.core.update.AppUpdateGate
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Raises the app-wide update gate on `426 APP_UPDATE_REQUIRED` (ADR 0001 envelope). The response is passed on
 * unchanged, so callers still get [ApiError.AppUpdateRequired] and keep the data they already show.
 */
class AppUpdateInterceptor(private val gate: AppUpdateGate, private val json: Json) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != HTTP_UPGRADE_REQUIRED) return response
        val body = runCatching {
            json.decodeFromString(ErrorBody.serializer(), response.peekBody(MAX_PEEK_BYTES).string())
        }.getOrNull()
        if (body?.code == APP_UPDATE_REQUIRED) gate.updateRequired(minimumVersionIn(body.message))
        return response
    }

    internal companion object {
        const val HTTP_UPGRADE_REQUIRED = 426
        const val APP_UPDATE_REQUIRED = "APP_UPDATE_REQUIRED"
        private const val MAX_PEEK_BYTES = 4_096L
        private val VERSION = Regex("""\d+\.\d+\.\d+""")

        fun minimumVersionIn(message: String?): String? = message?.let { VERSION.find(it)?.value }
    }
}
