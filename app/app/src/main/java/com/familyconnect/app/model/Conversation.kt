package com.familyconnect.app.model

/**
 * A row of the Messages sheet: the Family's group chat, or a direct conversation with
 * [peerUserId], the other Family Member. A row is opened by these ids, not a conversation id,
 * because the server gets or creates the conversation when it is opened.
 */
internal data class Conversation(
    val familyId: String,
    val name: String,
    val detail: String,
    val peerUserId: String? = null,
) {
    val isGroup: Boolean get() = peerUserId == null

    /** Unique within the sheet: the group chat by its Family, a direct conversation by its peer. */
    val key: String get() = peerUserId ?: familyId
}
