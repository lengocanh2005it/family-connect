package com.familyconnect.app.core.help

import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map

/**
 * Where a help message is. [STORED] means the server has it and the family will see it in the
 * chat; it does not mean anyone has read it, and delivery to their phones is not instant or guaranteed.
 */
internal enum class HelpDelivery {
    /** On this phone only: queued or being sent, and retried when the network returns. */
    WAITING,
    STORED,

    /** Retries ran out or the app must be updated. Sending the same text and location again with the same id starts over. */
    FAILED,
}

/**
 * A request for help written by a member to the Family's group chat (F20). It is an ordinary chat
 * message with the chat's access rules, never a call to an emergency or rescue service.
 */
internal interface HelpMessages {
    /**
     * Queues and sends the message. Create [clientMessageId] once per confirmed message and reuse it for
     * every retry: the same id is stored once. [location] is the optional snapshot; pass null to send none.
     * A retry must carry the same [text] and [location]: an id that already holds other content is refused with
     * [SendOutcome.Rejected] and the stored message is left as it was, so changed content needs a new id.
     * [SendOutcome.Rejected] also means nothing was kept, for example when the group chat is not known offline.
     */
    suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome

    /**
     * Delivery state of the message. Null when this phone holds nothing for [clientMessageId]: it was never
     * queued, it was rejected, the group chat is not known yet, or it was stored more than a day ago (the
     * outbox forgets sent entries after 24 hours; the message itself stays in the chat history).
     */
    fun delivery(familyId: String, clientMessageId: String): Flow<HelpDelivery?>
}

internal class OutboxHelpMessages @Inject constructor(
    private val outbox: MessageOutbox,
    private val chat: ChatRepository,
) : HelpMessages {
    override suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome =
        when (val group = chat.groupConversation(familyId)) {
            is ApiResult.Success -> outbox.sendHelp(familyId, group.value.id, clientMessageId, text, location)
            is ApiResult.Failure -> SendOutcome.Rejected(group.error)
        }

    override fun delivery(familyId: String, clientMessageId: String): Flow<HelpDelivery?> = flow {
        val group = chat.groupConversation(familyId) as? ApiResult.Success ?: return@flow emit(null)
        emitAll(
            outbox.messages(group.value.id).map { items ->
                when (items.firstOrNull { it.clientMessageId == clientMessageId }?.state) {
                    null -> null
                    OutboxState.QUEUED, OutboxState.SENDING -> HelpDelivery.WAITING
                    OutboxState.SENT -> HelpDelivery.STORED
                    OutboxState.FAILED -> HelpDelivery.FAILED
                }
            },
        )
    }.distinctUntilChanged()
}

/** The snapshot of a fix taken at [capturedAt]; null when its accuracy is unknown, since the contract requires one. */
internal fun LocationFix.toHelpSnapshot(capturedAt: Instant): LocationSnapshotDto? =
    accuracyMeters?.let { LocationSnapshotDto(latitude, longitude, it.toDouble(), capturedAt.toString()) }
