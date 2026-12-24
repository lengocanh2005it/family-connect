package com.familyconnect.app.ui.moments

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText

internal const val COMMENT_MAX_LENGTH = 2000

internal val MOMENT_GONE_MESSAGE = UiText(R.string.moments_gone)

internal data class MomentMessage(val text: UiText, val isError: Boolean = true)

internal val ApiError.isGone: Boolean get() = (this as? ApiError.Unexpected)?.status == 404

internal fun momentErrorMessage(error: ApiError): UiText = when {
    error == ApiError.Network -> UiText(R.string.moments_error_network)
    error == ApiError.Unauthorized -> UiText(R.string.moments_error_session)
    error is ApiError.Validation -> UiText(R.string.moments_error_validation)
    (error as? ApiError.Unexpected)?.status == 403 -> UiText(R.string.moments_error_author_only)
    error.isGone -> MOMENT_GONE_MESSAGE
    else -> UiText(R.string.moments_error_general)
}
