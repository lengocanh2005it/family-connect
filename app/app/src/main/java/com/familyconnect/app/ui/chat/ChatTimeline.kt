package com.familyconnect.app.ui.chat

import com.familyconnect.app.R
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.ui.common.model.UiText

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

/** True when [messages][index] is someone else's and the message before it is not from the same sender. */
internal fun startsSenderRun(messages: List<ChatMessage>, index: Int): Boolean {
    val message = messages[index]
    if (message.isMine) return false
    val previous = messages.getOrNull(index - 1) ?: return true
    return previous.senderId != message.senderId
}

/** The Family's active Members by user id, as far as the chat knows them. */
internal sealed interface MemberNames {
    /** The member list has not loaded (yet), so nobody can be named. */
    data object Unavailable : MemberNames
    data class Loaded(val byUserId: Map<String, String>) : MemberNames
}

/** Who sent a message. [known] is false for a placeholder label, which gets no initials. */
internal data class Sender(val name: String?, val known: Boolean, val placeholder: UiText? = null)

/** A sender missing from a loaded list has left the Family. */
internal fun MemberNames.senderOf(senderId: String): Sender = when (this) {
    MemberNames.Unavailable -> Sender(null, known = false, placeholder = UiText(R.string.chat_family_member))
    is MemberNames.Loaded -> byUserId[senderId]?.let { Sender(it, known = true) }
        ?: Sender(null, known = false, placeholder = UiText(R.string.chat_former_member))
}

internal const val UNSUPPORTED_MESSAGE_TEXT = "__unsupported_message_type__"
internal const val LOCATION_MESSAGE_TEXT = "__location_message__"
internal const val LEGACY_PHOTO_BODY = "📷 Photo"
