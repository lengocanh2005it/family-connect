package com.familyconnect.app.core.arrived

import android.content.Context
import androidx.core.content.ContextCompat
import com.familyconnect.app.api.location.CheckInEvent
import com.familyconnect.app.api.location.CheckInInput
import com.familyconnect.app.api.location.CheckInType
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.outbox.CheckInPayload
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** One stored Arrived tap (F26) and where each of its halves is. */
internal data class Arrival(
    val checkInId: String,
    val messageId: String,
    val placeId: String,
    val placeName: String,
    val createdAtEpochMs: Long,
    val checkIn: OutboxState,
    val message: OutboxState,
    val checkInFailure: String?,
    val messageFailure: String?,
    /** The check-in as the server stored it, once sent. */
    val event: CheckInEvent?,
) {
    val isPending get() = listOf(checkIn, message).any { it == OutboxState.QUEUED || it == OutboxState.SENDING }
}

internal enum class ArrivedStore { STORED, NEEDS_CONFIRMATION, NOT_STORED }

internal class Arrivals constructor(
    private val outbox: RoomMessageOutbox,
    private val json: Json,
    private val messageForPlace: (String) -> String,
) {
    @Inject
    constructor(@ApplicationContext context: Context, outbox: RoomMessageOutbox, json: Json) : this(
        outbox,
        json,
        { placeName -> arrivedText(ContextCompat.getContextForLanguage(context), placeName) },
    )

    /**
     * Stores the check-in (IN, MANUAL, no coordinates) and the chat message of one tap together. A private
     * place without confirmation stores neither.
     */
    suspend fun store(commandId: String, place: SavedPlace, privateNameConfirmed: Boolean): ArrivedStore {
        if (place.visibility == PlaceVisibility.PRIVATE && !privateNameConfirmed) return ArrivedStore.NEEDS_CONFIRMATION
        val input = CheckInInput(place.id, ArrivedCommand.checkInRequestId(commandId), CheckInType.IN)
        val stored = outbox.storeArrived(
            place.familyId, CheckInPayload(place.name, input), ArrivedCommand.messageId(commandId), messageForPlace(place.name),
        )
        return if (stored) ArrivedStore.STORED else ArrivedStore.NOT_STORED
    }

    /**
     * The first attempt of both halves of a stored tap, side by side; what fails stays in the outbox. Only stored
     * rows are sent, so a purge since [store] (leaving the Family, sign-out) is not undone.
     */
    suspend fun deliver(commandId: String): Unit = coroutineScope {
        launch { outbox.deliver(ArrivedCommand.messageId(commandId)) }
        launch { outbox.deliver(ArrivedCommand.checkInRequestId(commandId)) }
    }

    /** Retries one half with its own stored id. */
    suspend fun retry(id: String) = outbox.deliver(id)

    fun arrivals(familyId: String): Flow<List<Arrival>> = outbox.arrivals(familyId).map { rows ->
        val byKey = rows.associateBy { it.idempotencyKey }
        rows.filter { it.kind == OutboxEntity.KIND_CHECKIN }.mapNotNull { row ->
            val payload = runCatching { json.decodeFromString(CheckInPayload.serializer(), row.payload) }.getOrNull()
                ?: return@mapNotNull null
            val message = byKey[row.targetId]
            Arrival(
                checkInId = row.idempotencyKey,
                messageId = row.targetId,
                placeId = payload.input.placeId,
                placeName = payload.placeName,
                createdAtEpochMs = row.createdAtEpochMs,
                checkIn = row.state,
                // A refused message stays as FAILED, so a missing one was sent and has since been cleared.
                message = message?.state ?: OutboxState.SENT,
                checkInFailure = row.lastError.takeIf { row.state == OutboxState.FAILED },
                messageFailure = message?.lastError.takeIf { message?.state == OutboxState.FAILED },
                event = row.sentMessageJson?.let { json.decodeFromString(CheckInEvent.serializer(), it) },
            )
        }
    }.distinctUntilChanged()
}
