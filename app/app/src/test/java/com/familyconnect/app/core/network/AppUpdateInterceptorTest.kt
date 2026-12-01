package com.familyconnect.app.core.network

import com.familyconnect.app.core.update.AppUpdateGate
import com.familyconnect.app.core.update.AppUpdateState
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AppUpdateInterceptorTest {
    private val server = MockWebServer().apply { start() }
    private val gate = AppUpdateGate()
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .addInterceptor(ClientHeadersInterceptor("0.1.0"))
        .addInterceptor(AppUpdateInterceptor(gate, json))
        .build()

    @After fun tearDown() = server.shutdown()

    private fun call(): Pair<Int, String?> = client.newCall(Request.Builder().url(server.url("/v1/families")).build())
        .execute().use { it.code to it.body?.string() }

    @Test fun sendsPlatformAndVersionHeaders() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        call()
        val request = server.takeRequest()
        assertEquals("android", request.getHeader("X-Client-Platform"))
        assertEquals("0.1.0", request.getHeader("X-Client-Version"))
    }

    @Test fun appUpdateRequiredRaisesGateWithMinimumAndKeepsBodyForCaller() {
        val body = """{"code":"APP_UPDATE_REQUIRED","message":"Minimum supported version is 1.2.0"}"""
        server.enqueue(MockResponse().setResponseCode(426).setBody(body))
        val (status, received) = call()
        assertEquals(426, status)
        assertEquals(body, received)
        assertEquals(AppUpdateState.Required("1.2.0"), gate.state.value)
        assertEquals(ApiError.AppUpdateRequired, json.apiError(status, received))
    }

    @Test fun messageWithoutVersionStillRaisesGate() {
        server.enqueue(MockResponse().setResponseCode(426).setBody("""{"code":"APP_UPDATE_REQUIRED","message":"Update"}"""))
        call()
        assertEquals(AppUpdateState.Required(null), gate.state.value)
    }

    @Test fun laterResponseWithoutVersionKeepsKnownMinimum() {
        server.enqueue(MockResponse().setResponseCode(426).setBody("""{"code":"APP_UPDATE_REQUIRED","message":"Minimum supported version is 1.2.0"}"""))
        server.enqueue(MockResponse().setResponseCode(426).setBody("""{"code":"APP_UPDATE_REQUIRED","message":"Update"}"""))
        call()
        call()
        assertEquals(AppUpdateState.Required("1.2.0"), gate.state.value)
    }

    @Test fun otherStatusesAndOther426CodesLeaveGateAlone() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"UNAUTHORIZED","message":"no"}"""))
        server.enqueue(MockResponse().setResponseCode(426).setBody("""{"code":"SOMETHING_ELSE","message":"1.2.0"}"""))
        server.enqueue(MockResponse().setResponseCode(426).setBody("not json"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":"APP_UPDATE_REQUIRED"}"""))
        repeat(4) { call() }
        assertEquals(AppUpdateState.Supported, gate.state.value)
    }
}
