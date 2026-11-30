package com.familyconnect.app.model

import android.graphics.Bitmap
import java.util.UUID

internal data class Moment(
    val id: String = UUID.randomUUID().toString(),
    val author: String,
    val caption: String,
    val place: String?,
    val audience: String,
    val audienceId: String,
    val photo: Bitmap? = null,
    val liked: Boolean = false,
    val comments: List<MomentComment> = emptyList(),
)
