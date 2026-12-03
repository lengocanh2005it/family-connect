package com.familyconnect.app.ui.moments

import com.familyconnect.app.core.network.ApiError

internal const val COMMENT_MAX_LENGTH = 2000

internal const val MOMENT_GONE_MESSAGE = "This moment is no longer available."

internal data class MomentMessage(val text: String, val isError: Boolean = true)

internal val ApiError.isGone: Boolean get() = (this as? ApiError.Unexpected)?.status == 404

internal fun momentErrorMessage(error: ApiError): String = when {
    error == ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
    error == ApiError.Unauthorized -> "Your session has expired. Sign in again."
    error is ApiError.Validation -> error.message ?: "Please check what you wrote."
    (error as? ApiError.Unexpected)?.status == 403 -> "Only the author can change this."
    error.isGone -> MOMENT_GONE_MESSAGE
    else -> "Something went wrong. Please try again."
}
