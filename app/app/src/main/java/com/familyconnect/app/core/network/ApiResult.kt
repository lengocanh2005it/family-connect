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

/** The value, or else [onFailure] with the error; [onFailure] must leave the caller (return or throw). */
inline fun <T> ApiResult<T>.valueOr(onFailure: (ApiError) -> Nothing): T = when (this) {
    is ApiResult.Success -> value
    is ApiResult.Failure -> onFailure(error)
}

sealed interface ApiError {
    data class Validation(val message: String?) : ApiError
    data object EmailAlreadyExists : ApiError
    data object Unauthorized : ApiError
    data object AppUpdateRequired : ApiError
    data object Network : ApiError
    data object Storage : ApiError
    data class Unexpected(val status: Int?, val code: String?) : ApiError
}

@Serializable
internal data class ErrorBody(val code: String? = null, val message: String? = null)

suspend fun <T : Any> Json.apiCall(empty: T? = null, call: suspend () -> Response<T>): ApiResult<T> = try {
    val response = call()
    if (response.isSuccessful) {
        val value = response.body() ?: empty
        if (value != null) ApiResult.Success(value) else ApiResult.Failure(ApiError.Unexpected(response.code(), null))
    } else {
        ApiResult.Failure(apiError(response.code(), response.errorBody()?.string()))
    }
} catch (_: IOException) {
    ApiResult.Failure(ApiError.Network)
} catch (_: SerializationException) {
    ApiResult.Failure(ApiError.Unexpected(null, null))
}

fun Json.apiError(status: Int, rawBody: String?): ApiError {
    val body = rawBody?.let { runCatching { decodeFromString(ErrorBody.serializer(), it) }.getOrNull() }
    return when {
        status == 401 -> ApiError.Unauthorized
        status == 426 -> ApiError.AppUpdateRequired
        status == 400 && body?.code == "VALIDATION_FAILED" -> ApiError.Validation(body.message)
        status == 409 && body?.code == "EMAIL_ALREADY_EXISTS" -> ApiError.EmailAlreadyExists
        else -> ApiError.Unexpected(status, body?.code)
    }
}
