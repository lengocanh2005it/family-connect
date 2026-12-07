package com.familyconnect.app.ui.chat

import com.familyconnect.app.model.ChatMessage

private val serverOrder = compareBy<ChatMessage>({ it.createdAt }, { it.id })

/**
 * Merges [incoming] into [current]. Stored messages are deduplicated by server id and
 * ordered by server time then id, never by arrival order. A stored message replaces the
 * unsent copy with the same clientMessageId. Unsent messages stay last, in send order.
 */
internal fun mergeMessages(current: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
    val stored = (current + incoming).filter { it.id != null }.associateBy { it.id }.values
    val storedClientIds = stored.mapTo(HashSet()) { it.clientMessageId }
    val unsent = (current + incoming)
        .filter { it.id == null && it.clientMessageId !in storedClientIds }
        .associateBy { it.clientMessageId }
        .values
    return stored.sortedWith(serverOrder) + unsent
}
