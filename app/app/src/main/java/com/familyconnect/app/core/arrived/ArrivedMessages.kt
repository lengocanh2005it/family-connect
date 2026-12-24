package com.familyconnect.app.core.arrived

import android.content.Context
import androidx.core.content.ContextCompat
import com.familyconnect.app.R
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.outbox.OutboxMessage
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.SendOutcome
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/**
 * Ids of one Arrived tap (F26). The check-in and the chat message are two requests with their own
 * retries; both ids come from one local command id, so a retry or a double tap of the same command
 * reaches the server with the same idempotency keys and stores one check-in and one message.
 */
internal object ArrivedCommand {
    /** A new local command id. Keep it for every retry of the same tap. */
    fun newId(): String = UUID.randomUUID().toString()

    /** `requestId` of `POST /v1/families/:id/checkins`. */
    fun checkInRequestId(commandId: String): String = derive("checkin", commandId)

    /** `clientMessageId` of `POST /v1/conversations/:id/messages`. */
    fun messageId(commandId: String): String = derive("message", commandId)

    private fun derive(part: String, commandId: String): String =
        UUID.nameUUIDFromBytes("arrived:$part:$commandId".toByteArray()).toString()
}

internal sealed interface ArrivedMessageOutcome {
    /** The message is in the outbox; [outcome] is its first delivery attempt. */
    data class Delivery(val outcome: SendOutcome) : ArrivedMessageOutcome

    /** The place is private: nothing was stored or sent. Ask the user, then send again with the confirmation. */
    data object NeedsConfirmation : ArrivedMessageOutcome
}

/** The group-chat half of Arrived (F26). [Arrivals] stores it together with the check-in half. */
internal interface ArrivedMessages {
    /**
     * Posts "Arrived at [place]" to the Family's group chat through its own outbox entry.
     * Safe to call again with the same [commandId]: the first stored body wins and nothing is posted twice.
     */
    suspend fun send(commandId: String, place: SavedPlace, privateNameConfirmed: Boolean = false): ArrivedMessageOutcome

    /** Delivery state of the message of [commandId]; null when nothing is stored for it. */
    fun delivery(commandId: String): Flow<OutboxMessage?>
}

internal fun arrivedText(context: Context, placeName: String) =
    context.getString(R.string.arrived_at, placeName)

internal class OutboxArrivedMessages(
    private val outbox: RoomMessageOutbox,
    private val messageForPlace: (String) -> String,
) : ArrivedMessages {
    @Inject
    constructor(@ApplicationContext context: Context, outbox: RoomMessageOutbox) : this(
        outbox,
        { placeName -> arrivedText(ContextCompat.getContextForLanguage(context), placeName) },
    )

    override suspend fun send(commandId: String, place: SavedPlace, privateNameConfirmed: Boolean): ArrivedMessageOutcome {
        if (place.visibility == PlaceVisibility.PRIVATE && !privateNameConfirmed) return ArrivedMessageOutcome.NeedsConfirmation
        val outcome = outbox.sendArrivedToGroup(place.familyId, ArrivedCommand.messageId(commandId), messageForPlace(place.name))
        return ArrivedMessageOutcome.Delivery(outcome)
    }

    override fun delivery(commandId: String): Flow<OutboxMessage?> = outbox.message(ArrivedCommand.messageId(commandId))
}
