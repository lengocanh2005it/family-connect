package com.familyconnect.app.model

import java.util.UUID

internal data class MomentComment(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val parentId: String? = null,
)
