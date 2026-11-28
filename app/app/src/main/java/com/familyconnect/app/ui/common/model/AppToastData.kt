package com.familyconnect.app.ui.common.model

class AppToastData internal constructor(
    val message: String,
    val type: AppToastType,
    val title: String?,
    val duration: AppToastDuration,
    val action: AppToastAction?,
)
