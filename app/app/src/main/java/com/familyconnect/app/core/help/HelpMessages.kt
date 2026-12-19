package com.familyconnect.app.core.help

import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.isRetryable
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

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

@Serializable
internal data class HelpRequest(
    val clientMessageId: String,
    val text: String,
    val location: LocationSnapshotDto?,
    val delivery: HelpDelivery,
)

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
     * Offline the message waits on this phone, also when the family's group chat was never opened: the chat is
     * then looked up when the message is delivered. [SendOutcome.Rejected] means nothing was kept, for example
     * when the caller is no longer a member of the family.
     */
    suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome

    /**
     * Delivery state of the message. Null when this phone holds nothing for [clientMessageId]: it was never
     * queued, it was rejected (also while it waited: a state that goes from WAITING to null was not sent), or it was stored more than a day ago (the
     * outbox forgets sent entries after 24 hours; the message itself stays in the chat history).
     */
    fun delivery(clientMessageId: String): Flow<HelpDelivery?>

    /** The caller's retained requests, including failures queued before the group chat was known. */
    fun requests(familyId: String): Flow<List<HelpRequest>>
}

internal class OutboxHelpMessages @Inject constructor(
    private val outbox: RoomMessageOutbox,
    private val chat: ChatRepository,
) : HelpMessages {
    override suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome =
        when (val group = chat.groupConversation(familyId)) {
            // Known (also from the cache when offline): the waiting message shows in that chat at once.
            is ApiResult.Success -> outbox.sendHelp(familyId, group.value.id, clientMessageId, text, location)
            // Not known and not reachable: keep the message and look the group up when it is delivered.
            is ApiResult.Failure ->
                if (group.error.isRetryable) {
                    outbox.sendHelpToGroup(familyId, clientMessageId, text, location)
                } else {
                    SendOutcome.Rejected(group.error)
                }
        }

    override fun delivery(clientMessageId: String): Flow<HelpDelivery?> = outbox.message(clientMessageId).map { message ->
        when (message?.state) {
            null -> null
            OutboxState.QUEUED, OutboxState.SENDING -> HelpDelivery.WAITING
            OutboxState.SENT -> HelpDelivery.STORED
            OutboxState.FAILED -> HelpDelivery.FAILED
        }
    }.distinctUntilChanged()

    override fun requests(familyId: String): Flow<List<HelpRequest>> = outbox.helpMessages(familyId).map { items ->
        items.map {
            HelpRequest(it.clientMessageId, it.body, it.location, when (it.state) {
                OutboxState.QUEUED, OutboxState.SENDING -> HelpDelivery.WAITING
                OutboxState.SENT -> HelpDelivery.STORED
                OutboxState.FAILED -> HelpDelivery.FAILED
            })
        }
    }.distinctUntilChanged()
}

/** The snapshot of a fix taken at [capturedAt]; null when its accuracy is unknown, since the contract requires one. */
internal fun LocationFix.toHelpSnapshot(capturedAt: Instant): LocationSnapshotDto? =
    accuracyMeters?.let { LocationSnapshotDto(latitude, longitude, it.toDouble(), capturedAt.toString()) }
