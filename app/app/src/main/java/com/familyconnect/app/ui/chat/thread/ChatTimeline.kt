package com.familyconnect.app.ui.chat.thread

import com.familyconnect.app.dto.MessageResponse
import java.time.Instant

internal enum class DeliveryStatus { Sent, Pending, Failed }

/** One row in the chat. [serverId] and [createdAt] are null until the server stores the message. */
internal data class ChatItem(
    val clientMessageId: String,
    val body: String?,
    val senderId: String?,
    val status: DeliveryStatus,
    val serverId: String? = null,
    val createdAt: Instant? = null,
) {
    companion object {
        fun from(message: MessageResponse) = ChatItem(
            clientMessageId = message.clientMessageId,
            body = message.body,
            senderId = message.senderId,
            status = DeliveryStatus.Sent,
            serverId = message.id,
            createdAt = Instant.parse(message.createdAt),
        )
    }
}

internal object ChatTimeline {
    private val serverOrder = compareBy<ChatItem>({ it.createdAt }, { it.serverId })

    /**
     * Merges server messages into the timeline, oldest first.
     *
     * Stored messages are keyed by server id, so pages and retries that overlap never duplicate a row,
     * and they are ordered by server time then id (the contract's order), whatever order they arrived in.
     * A stored message replaces the local pending or failed row with the same clientMessageId.
     * Rows that are still local stay at the end in the order they were written.
     */
    fun merge(current: List<ChatItem>, incoming: List<MessageResponse>): List<ChatItem> {
        val stored = LinkedHashMap<String, ChatItem>()
        current.forEach { item -> item.serverId?.let { stored[it] = item } }
        incoming.forEach { stored[it.id] = ChatItem.from(it) }
        val storedClientIds = stored.values.mapTo(HashSet()) { it.clientMessageId }
        val local = current.filter { it.serverId == null && it.clientMessageId !in storedClientIds }
        return stored.values.sortedWith(serverOrder) + local
    }

    /** Drops the stored messages with these server ids (sync tombstones). Unknown ids are ignored. */
    fun remove(current: List<ChatItem>, serverIds: Set<String>): List<ChatItem> =
        if (serverIds.isEmpty()) current else current.filter { it.serverId == null || it.serverId !in serverIds }
}
