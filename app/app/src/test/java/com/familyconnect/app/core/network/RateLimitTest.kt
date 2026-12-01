package com.familyconnect.app.core.network

import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.ui.auth.loginMessage
import com.familyconnect.app.ui.auth.registerMessage
import com.familyconnect.app.ui.inbox.message
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response

/** HTTP 429 from the API rate limits (`TOO_MANY_REQUESTS` + `Retry-After` in seconds). */
class RateLimitTest {
    private val json = NetworkModule.json()
    private val body = """{"code":"TOO_MANY_REQUESTS","message":"Too many requests"}"""

    private fun tooManyRequests(retryAfter: String?): Response<Unit> {
        val raw = okhttp3.Response.Builder()
            .request(Request.Builder().url("http://localhost/v1/auth/login").build())
            .protocol(Protocol.HTTP_1_1)
            .code(429)
            .message("Too Many Requests")
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .build()
        return Response.error(body.toResponseBody("application/json".toMediaType()), raw)
    }

    @Test
    fun `429 maps to RateLimited with the Retry-After seconds`() = runTest {
        val result = json.apiCall { tooManyRequests("120") }
        assertEquals(ApiResult.Failure(ApiError.RateLimited(retryAfterSeconds = 120)), result)
    }

    @Test
    fun `429 without a usable Retry-After maps to RateLimited with no wait`() = runTest {
        assertEquals(ApiResult.Failure(ApiError.RateLimited(null)), json.apiCall { tooManyRequests(null) })
        assertEquals(
            ApiResult.Failure(ApiError.RateLimited(null)),
            json.apiCall { tooManyRequests("Wed, 21 Oct 2026 07:28:00 GMT") },
        )
        assertEquals(ApiResult.Failure(ApiError.RateLimited(null)), json.apiCall { tooManyRequests("-5") })
    }

    @Test
    fun `message rounds the wait up to whole minutes, or seconds under a minute`() {
        assertEquals("Too many attempts. Try again in 1 second.", ApiError.RateLimited(1).friendlyMessage())
        assertEquals("Too many attempts. Try again in 45 seconds.", ApiError.RateLimited(45).friendlyMessage())
        assertEquals("Too many attempts. Try again in 1 minute.", ApiError.RateLimited(60).friendlyMessage())
        assertEquals("Too many attempts. Try again in 2 minutes.", ApiError.RateLimited(61).friendlyMessage())
        assertEquals("Too many attempts. Try again in 15 minutes.", ApiError.RateLimited(900).friendlyMessage())
        assertEquals("Too many attempts. Wait a moment and try again.", ApiError.RateLimited(null).friendlyMessage())
        assertEquals("Too many attempts. Wait a moment and try again.", ApiError.RateLimited(0).friendlyMessage())
    }

    @Test
    fun `sign-in, sign-up and inbox show the rate limit message`() {
        val error = ApiError.RateLimited(300)
        val expected = "Too many attempts. Try again in 5 minutes."
        assertEquals(expected, error.loginMessage())
        assertEquals(expected, error.registerMessage())
        assertEquals(expected, error.message())
    }
}
