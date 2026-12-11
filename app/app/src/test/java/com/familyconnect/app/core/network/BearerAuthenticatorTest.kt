package com.familyconnect.app.core.network

import java.io.IOException
import com.familyconnect.app.api.chat.ChatService
import com.familyconnect.app.api.chat.SendMessageRequest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BearerAuthenticatorTest {
    @Test
    fun anOldRequestCannotUseANewAccountsCredentials() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val old = AccessToken("synthetic-old", 1, 0)
            var current = old
            val tokens = object : AccessTokenProvider {
                override fun current() = current
                override suspend fun refresh(expired: AccessToken): AccessToken? = null
            }
            val bearer = BearerAuthenticator(tokens, server.url("/"))
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    current = AccessToken("synthetic-new-account", 2, 0)
                    chain.proceed(chain.request())
                }
                .addInterceptor(bearer).build()
            val request = Request.Builder().url(server.url("/v1/conversations/test/messages"))
                .tag(AccessToken::class.java, old).build()
            assertThrows(IOException::class.java) { client.newCall(request).execute().close() }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun retrofitCarriesTheOutboxSessionToTheInterceptor() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            val tokens = object : AccessTokenProvider {
                override fun current() = AccessToken("synthetic-new-account", 2, 0)
                override suspend fun refresh(expired: AccessToken): AccessToken? = null
            }
            val client = OkHttpClient.Builder().addInterceptor(BearerAuthenticator(tokens, server.url("/"))).build()
            val service = Retrofit.Builder().baseUrl(server.url("/"))
                .client(client).addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                .build().create(ChatService::class.java)
            val result = Json.apiCall {
                service.send("synthetic-chat", SendMessageRequest("synthetic-command", "synthetic body"),
                    AccessToken("synthetic-old", 1, 0))
            }
            assertEquals(ApiResult.Failure(ApiError.Network), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun aTokenRotationWithinTheSameSessionUsesTheFreshCredential() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val tokens = object : AccessTokenProvider {
                override fun current() = AccessToken("synthetic-rotated", 1, 1)
                override suspend fun refresh(expired: AccessToken): AccessToken? = null
            }
            val client = OkHttpClient.Builder().addInterceptor(BearerAuthenticator(tokens, server.url("/"))).build()
            val request = Request.Builder().url(server.url("/v1/conversations/test/messages"))
                .tag(AccessToken::class.java, AccessToken("synthetic-old", 1, 0)).build()
            client.newCall(request).execute().use { assertEquals(200, it.code) }
            assertEquals("Bearer synthetic-rotated", server.takeRequest().getHeader("Authorization"))
        }
    }
}
