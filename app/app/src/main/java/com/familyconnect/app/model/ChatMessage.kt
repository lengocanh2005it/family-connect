package com.familyconnect.app.model

internal data class ChatMessage(val conversationId: String, val text: String, val isMine: Boolean)
