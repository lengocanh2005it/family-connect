package com.familyconnect.app.model

import java.util.UUID

internal data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val isGroup: Boolean,
    val detail: String,
    val memberIds: Set<String> = emptySet(),
)
