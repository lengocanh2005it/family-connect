package com.familyconnect.app.core.network

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

class BearerAuthenticator(
    private val tokens: AccessTokenProvider,
    private val apiBaseUrl: HttpUrl,
) : Interceptor, Authenticator {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = tokens.current()
        val expected = request.tag(AccessToken::class.java)
        if (expected != null && expected.sessionId != token?.sessionId) {
            throw IOException("The request belongs to an ended session")
        }
        if (token == null || !request.url.isSameOrigin(apiBaseUrl)) return chain.proceed(request)
        return chain.proceed(request.withToken(token))
    }

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null
        val expired = response.request.tag(AccessToken::class.java) ?: return null
        val fresh = runBlocking { tokens.refresh(expired) } ?: return null
        return response.request.withToken(fresh)
    }

    private fun Request.withToken(token: AccessToken): Request = newBuilder()
        .header("Authorization", "Bearer ${token.value}")
        .tag(AccessToken::class.java, token)
        .build()

    private fun HttpUrl.isSameOrigin(other: HttpUrl) =
        scheme == other.scheme && host == other.host && port == other.port
}
