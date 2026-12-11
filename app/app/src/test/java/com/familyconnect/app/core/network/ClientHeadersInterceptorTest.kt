package com.familyconnect.app.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientHeadersInterceptorTest {
    @Test fun marksUpdateRequiredOn426AndSendsVersionHeaders() {
        val state = AppUpdateRequiredState()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(426))
            val client = OkHttpClient.Builder()
                .addInterceptor(ClientHeadersInterceptor("1.2.3", state))
                .build()
            client.newCall(Request.Builder().url(server.url("/v1/families")).build())
                .execute().use { response -> assertEquals(426, response.code) }

            assertTrue(state.required.value)
            val sent = server.takeRequest()
            assertEquals("android", sent.getHeader("X-Client-Platform"))
            assertEquals("1.2.3", sent.getHeader("X-Client-Version"))
        }
    }

    @Test fun leavesTheFlagUnsetOnSuccess() {
        val state = AppUpdateRequiredState()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            val client = OkHttpClient.Builder()
                .addInterceptor(ClientHeadersInterceptor("1.2.3", state))
                .build()
            client.newCall(Request.Builder().url(server.url("/v1/families")).build())
                .execute().use { response -> assertEquals(200, response.code) }

            assertFalse(state.required.value)
        }
    }
}
