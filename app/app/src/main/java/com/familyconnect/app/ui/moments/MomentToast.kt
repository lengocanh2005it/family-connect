package com.familyconnect.app.ui.moments

import android.content.Context
import com.familyconnect.app.ui.common.components.AppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.resolve

internal fun AppToastState.show(context: Context, message: MomentMessage) =
    show(message.text.resolve(context), if (message.isError) AppToastType.Error else AppToastType.Success)
