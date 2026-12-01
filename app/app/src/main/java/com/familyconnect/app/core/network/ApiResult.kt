package com.familyconnect.app.core.network

import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import retrofit2.Response

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

sealed interface ApiError {
    data class Validation(val message: String?) : ApiError
    data object EmailAlreadyExists : ApiError
    data object Unauthorized : ApiError
    data object AppUpdateRequired : ApiError
    data object Network : ApiError
    data object Storage : ApiError

    /** 429 from a rate limit; [retryAfterSeconds] is the `Retry-After` header when it is a positive number. */
    data class RateLimited(val retryAfterSeconds: Long?) : ApiError
    data class Unexpected(val status: Int?, val code: String?) : ApiError
}

/** 400 `SYNC_CURSOR_INVALID` from a `.../changes` route: drop the cursor and sync from scratch. */
val ApiError.isSyncCursorInvalid: Boolean
    get() = this is ApiError.Unexpected && status == 400 && code == "SYNC_CURSOR_INVALID"

/**
 * 404 `NOT_FOUND`: the caller is not (or no longer) a member, or the item is gone. The server answers
 * the same for both, so an outsider learns nothing.
 */
val ApiError.isNotFound: Boolean
    get() = this is ApiError.Unexpected && status == 404

@Serializable
internal data class ErrorBody(val code: String? = null, val message: String? = null)

suspend fun <T : Any> Json.apiCall(empty: T? = null, call: suspend () -> Response<T>): ApiResult<T> = try {
    val response = call()
    if (response.isSuccessful) {
        val value = response.body() ?: empty
        if (value != null) ApiResult.Success(value) else ApiResult.Failure(ApiError.Unexpected(response.code(), null))
    } else {
        ApiResult.Failure(apiError(response.code(), response.errorBody()?.string(), response.headers()["Retry-After"]))
    }
} catch (_: IOException) {
    ApiResult.Failure(ApiError.Network)
} catch (_: SerializationException) {
    ApiResult.Failure(ApiError.Unexpected(null, null))
}

fun Json.apiError(status: Int, rawBody: String?, retryAfter: String? = null): ApiError {
    val body = rawBody?.let { runCatching { decodeFromString(ErrorBody.serializer(), it) }.getOrNull() }
    return when {
        status == 401 -> ApiError.Unauthorized
        status == 426 -> ApiError.AppUpdateRequired
        status == 429 -> ApiError.RateLimited(retryAfter?.trim()?.toLongOrNull()?.takeIf { it > 0 })
        status == 400 && body?.code == "VALIDATION_FAILED" -> ApiError.Validation(body.message)
        status == 409 && body?.code == "EMAIL_ALREADY_EXISTS" -> ApiError.EmailAlreadyExists
        else -> ApiError.Unexpected(status, body?.code)
    }
}

/**
 * Shared text for a 429: "Too many attempts. Try again in N minutes." Seconds under a
 * minute, whole minutes (rounded up) from there on. Every screen's error mapping uses it.
 */
fun ApiError.RateLimited.friendlyMessage(): String {
    val seconds = retryAfterSeconds?.takeIf { it > 0 } ?: return "Too many attempts. Wait a moment and try again."
    val wait = if (seconds < 60) {
        if (seconds == 1L) "1 second" else "$seconds seconds"
    } else {
        val minutes = (seconds + 59) / 60
        if (minutes == 1L) "1 minute" else "$minutes minutes"
    }
    return "Too many attempts. Try again in $wait."
}
