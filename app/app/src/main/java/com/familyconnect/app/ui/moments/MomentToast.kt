package com.familyconnect.app.ui.moments

import com.familyconnect.app.ui.common.components.AppToastState
import com.familyconnect.app.ui.common.model.AppToastType

internal fun AppToastState.show(message: MomentMessage) =
    show(message.text, if (message.isError) AppToastType.Error else AppToastType.Success)
