package com.familyconnect.app.model

import java.time.Instant
import java.util.UUID

internal data class MomentComment(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val authorName: String = "You",
    val createdAt: Instant = Instant.now(),
)
