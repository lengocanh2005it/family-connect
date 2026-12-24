package com.familyconnect.app.ui.moments

import com.familyconnect.app.R
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.ui.common.model.UiText
import org.junit.Assert.assertEquals
import org.junit.Test

class MomentMessagesTest {
    @Test
    fun validationErrorsUseTheAppMessageAndNeverTheServerText() {
        assertEquals(UiText(R.string.moments_error_validation), momentErrorMessage(ApiError.Validation("private server detail")))
    }
}
