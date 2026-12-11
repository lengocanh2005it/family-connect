package com.familyconnect.app.core.help

import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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
     * The message is kept on this phone first and the family's group chat is looked up when it is delivered,
     * so it also waits when the phone is offline and the chat was never opened.
     */
    suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome

    /**
     * Delivery state of the message. Null when this phone holds nothing for [clientMessageId]: it was never
     * queued, it was rejected, or it was stored more than a day ago (the
     * outbox forgets sent entries after 24 hours; the message itself stays in the chat history).
     */
    fun delivery(clientMessageId: String): Flow<HelpDelivery?>
}

internal class OutboxHelpMessages @Inject constructor(private val outbox: RoomMessageOutbox) : HelpMessages {
    override suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome =
        outbox.sendHelpToGroup(familyId, clientMessageId, text, location)

    override fun delivery(clientMessageId: String): Flow<HelpDelivery?> = outbox.message(clientMessageId).map { message ->
        when (message?.state) {
            null -> null
            OutboxState.QUEUED, OutboxState.SENDING -> HelpDelivery.WAITING
            OutboxState.SENT -> HelpDelivery.STORED
            OutboxState.FAILED -> HelpDelivery.FAILED
        }
    }.distinctUntilChanged()
}

/** The snapshot of a fix taken at [capturedAt]; null when its accuracy is unknown, since the contract requires one. */
internal fun LocationFix.toHelpSnapshot(capturedAt: Instant): LocationSnapshotDto? =
    accuracyMeters?.let { LocationSnapshotDto(latitude, longitude, it.toDouble(), capturedAt.toString()) }
