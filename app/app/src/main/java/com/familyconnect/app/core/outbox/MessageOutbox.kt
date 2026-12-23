package com.familyconnect.app.core.outbox

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.location.CheckInEvent
import com.familyconnect.app.api.location.CheckInInput
import com.familyconnect.app.api.location.PlacesRepository
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.userId
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal sealed interface SendOutcome {
    data class Sent(val message: MessageDto) : SendOutcome
    data object Queued : SendOutcome
    data object Failed : SendOutcome
    data class Rejected(val error: ApiError) : SendOutcome
}

internal data class OutboxMessage(
    val clientMessageId: String,
    val body: String,
    val state: OutboxState,
    val sentMessage: MessageDto? = null,
    val failureReason: String? = null,
    val isHelp: Boolean = false,
    val mediaId: String? = null,
    val location: LocationSnapshotDto? = null,
)

@Serializable
internal data class HelpPayload(val body: String, val location: LocationSnapshotDto? = null)

@Serializable
internal data class PhotoPayload(val mediaId: String)

@Serializable
internal data class CheckInPayload(val placeName: String, val input: CheckInInput)

internal interface MessageOutbox {
    suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String): SendOutcome

    suspend fun sendHelp(
        familyId: String,
        conversationId: String,
        clientMessageId: String,
        body: String,
        location: LocationSnapshotDto?,
    ): SendOutcome

    suspend fun sendPhoto(familyId: String, conversationId: String, clientMessageId: String, mediaId: String): SendOutcome
    fun messages(conversationId: String): Flow<List<OutboxMessage>>
}

internal interface OutboxScheduler {
    fun schedule()
    fun cancel()
}

@Singleton
internal class RoomMessageOutbox @Inject constructor(
    private val dao: OutboxDao,
    private val chat: ChatRepository,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
    private val policy: CachePolicy,
    private val tokens: AccessTokenProvider,
    private val json: Json,
    private val moments: MomentDelivery,
    private val places: PlacesRepository,
) : MessageOutbox {
    override suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String) =
        enqueue(OutboxEntity.KIND_MESSAGE, familyId, conversationId, clientMessageId, body)

    override suspend fun sendHelp(
        familyId: String, conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?,
    ) = enqueue(
        OutboxEntity.KIND_HELP, familyId, conversationId, clientMessageId,
        json.encodeToString(HelpPayload.serializer(), HelpPayload(body, location)),
    )

    override suspend fun sendPhoto(
        familyId: String, conversationId: String, clientMessageId: String, mediaId: String,
    ) = enqueue(
        OutboxEntity.KIND_PHOTO, familyId, conversationId, clientMessageId,
        json.encodeToString(PhotoPayload.serializer(), PhotoPayload(mediaId)),
    )

    private suspend fun enqueue(kind: String, familyId: String, conversationId: String, clientMessageId: String, payload: String): SendOutcome {
        val epoch = policy.epoch()
        val session = tokens.current() ?: return SendOutcome.Rejected(ApiError.Unauthorized)
        val owner = session.userId() ?: return SendOutcome.Rejected(ApiError.Unauthorized)
        val now = clock.millis()
        var alreadySent: MessageDto? = null
        var changed = false
        val persisted = withContext(NonCancellable) {
            policy.writeIfCurrent(epoch) {
                val existing = dao.find(clientMessageId)
                when {
                    kind == OutboxEntity.KIND_HELP && existing != null && (existing.kind != kind || existing.payload != payload) ->
                        changed = true
                    existing?.state == OutboxState.SENT && existing.ownerUserId == owner -> alreadySent = existing.sentMessage()
                    existing == null -> dao.insert(
                        OutboxEntity(
                            clientMessageId, kind, familyId, conversationId, payload,
                            OutboxState.QUEUED, 0, null, now, now, appVersion = BuildConfig.VERSION_NAME, ownerUserId = owner,
                        ),
                    )
                    existing.state == OutboxState.FAILED -> dao.requeue(clientMessageId, now)
                }
                scheduler.schedule()
            }
        }
        if (!persisted) return SendOutcome.Rejected(ApiError.Unauthorized)
        if (changed) return SendOutcome.Rejected(ApiError.Validation("This id already holds another help message."))
        alreadySent?.let { return SendOutcome.Sent(it) }
        return attempt(clientMessageId, epoch, session) ?: if (policy.epoch() == epoch) {
            SendOutcome.Queued
        } else {
            SendOutcome.Rejected(ApiError.Unauthorized)
        }
    }

    suspend fun sendToGroup(familyId: String, clientMessageId: String, body: String): SendOutcome =
        send(familyId, UNRESOLVED_GROUP, clientMessageId, body)

    suspend fun sendArrivedToGroup(familyId: String, clientMessageId: String, body: String): SendOutcome =
        enqueue(OutboxEntity.KIND_ARRIVED, familyId, UNRESOLVED_GROUP, clientMessageId, body)

    /**
     * Stores both halves of one Arrived tap (F26) in one transaction, without sending them, so a process that
     * dies right after loses neither. False when nothing was stored.
     */
    suspend fun storeArrived(familyId: String, checkIn: CheckInPayload, messageKey: String, body: String): Boolean {
        val epoch = policy.epoch()
        val owner = tokens.current()?.userId() ?: return false
        val now = clock.millis()
        fun row(key: String, kind: String, targetId: String, payload: String) = OutboxEntity(
            key, kind, familyId, targetId, payload,
            OutboxState.QUEUED, 0, null, now, now, appVersion = BuildConfig.VERSION_NAME, ownerUserId = owner,
        )
        return withContext(NonCancellable) {
            policy.writeIfCurrent(epoch) {
                dao.insertAll(
                    listOf(
                        row(
                            checkIn.input.requestId, OutboxEntity.KIND_CHECKIN, messageKey,
                            json.encodeToString(CheckInPayload.serializer(), checkIn),
                        ),
                        row(messageKey, OutboxEntity.KIND_ARRIVED, UNRESOLVED_GROUP, body),
                    ),
                )
                scheduler.schedule()
            }
        }
    }

    /** Sends one stored entry now; a FAILED one is queued again first (a user retry). */
    suspend fun deliver(key: String) {
        val epoch = policy.epoch()
        val session = tokens.current() ?: return
        policy.writeIfCurrent(epoch) {
            if (dao.find(key)?.ownerUserId != session.userId()) return@writeIfCurrent
            dao.requeue(key, clock.millis())
            scheduler.schedule()
        }
        attempt(key, epoch, session)
    }

    /** The caller's Arrived rows of the Family, both halves, newest first. */
    fun arrivals(familyId: String): Flow<List<OutboxEntity>> = dao.arrivals(familyId).map { rows ->
        val owner = tokens.current()?.userId()
        rows.filter { it.ownerUserId == owner }
    }

    override fun messages(conversationId: String): Flow<List<OutboxMessage>> =
        dao.messages(conversationId).map { items ->
            val owner = tokens.current()?.userId()
            items.filter { it.ownerUserId == owner }.mapNotNull { it.toMessage() }
        }

    fun message(clientMessageId: String): Flow<OutboxMessage?> = dao.observe(clientMessageId).map { item ->
        item?.takeIf { it.kind in CHAT_KINDS && it.ownerUserId == tokens.current()?.userId() }?.toMessage()
    }

    fun helpMessages(familyId: String): Flow<List<OutboxMessage>> = dao.helpMessages(familyId).map { items ->
        val owner = tokens.current()?.userId()
        items.filter { it.ownerUserId == owner }.mapNotNull { it.toMessage() }
    }

    suspend fun sendHelpToGroup(familyId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?): SendOutcome =
        sendHelp(familyId, UNRESOLVED_GROUP, clientMessageId, body, location)

    private fun OutboxEntity.sentMessage() = sentMessageJson?.let { json.decodeFromString(MessageDto.serializer(), it) }

    private fun OutboxEntity.toMessage(): OutboxMessage? {
        val isHelp = kind == OutboxEntity.KIND_HELP
        val help = if (isHelp) help() ?: return null else null
        val photo = if (kind == OutboxEntity.KIND_PHOTO) photo() ?: return null else null
        val body = when {
            help != null -> help.body
            photo != null -> "📷 Photo"
            else -> payload
        }
        return OutboxMessage(
            idempotencyKey, body, state, sentMessage(), lastError.takeIf { state == OutboxState.FAILED },
            isHelp, photo?.mediaId, help?.location,
        )
    }

    private fun OutboxEntity.help(): HelpPayload? =
        runCatching { json.decodeFromString(HelpPayload.serializer(), payload) }.getOrNull()

    private fun OutboxEntity.photo(): PhotoPayload? =
        runCatching { json.decodeFromString(PhotoPayload.serializer(), payload) }.getOrNull()

    private suspend fun conversationOf(item: OutboxEntity, epoch: Long): ApiResult<String> {
        if (item.targetId != UNRESOLVED_GROUP) return ApiResult.Success(item.targetId)
        return when (val group = chat.groupConversation(item.familyId)) {
            is ApiResult.Success -> {
                policy.writeIfCurrent(epoch) { dao.updateTarget(item.idempotencyKey, group.value.id) }
                ApiResult.Success(group.value.id)
            }
            is ApiResult.Failure -> group
        }
    }

    suspend fun flush(): Boolean {
        val epoch = policy.epoch()
        val now = clock.millis()
        if (!policy.writeIfCurrent(epoch) {
            dao.requeueStuck(before = now - STUCK_SENDING_MS)
            dao.deleteSentBefore(before = now - SENT_RETENTION_MS)
        }) return false
        if (dao.unsettledCount() == 0) return true
        val session = tokens.current() ?: return false
        // Check-ins go first and never hold back the queue: the two halves of Arrived are independent.
        for (item in dao.queued().sortedBy { it.kind != OutboxEntity.KIND_CHECKIN }) {
            val waiting = attempt(item.idempotencyKey, epoch, session) == SendOutcome.Queued
            if (waiting && item.kind != OutboxEntity.KIND_CHECKIN) return false
        }
        return dao.unsettledCount() == 0
    }

    private suspend fun attempt(key: String, epoch: Long, session: AccessToken): SendOutcome? {
        var claimed = false
        try {
            val current = withContext(NonCancellable) {
                policy.writeIfCurrent(epoch) { claimed = dao.claim(key, clock.millis()) != 0 }
            }
            if (!current || !claimed) return null
            currentCoroutineContext().ensureActive()
            val item = dao.find(key) ?: return null
            if (policy.epoch() != epoch || tokens.current()?.sessionId != session.sessionId) return null
            if (item.ownerUserId != session.userId()) {
                policy.writeIfCurrent(epoch) { dao.delete(key) }
                return SendOutcome.Rejected(ApiError.Unauthorized)
            }
            if (item.kind == OutboxEntity.KIND_MOMENT) {
                return if (moments.deliver(item, epoch, session)) SendOutcome.Queued else null
            }
            if (item.kind == OutboxEntity.KIND_CHECKIN) return deliverCheckIn(item, epoch, session)
            val help = if (item.kind == OutboxEntity.KIND_HELP) {
                item.help() ?: run {
                    policy.writeIfCurrent(epoch) { dao.delete(key) }
                    return SendOutcome.Rejected(ApiError.Storage)
                }
            } else {
                null
            }
            val conversation = conversationOf(item, epoch)
            if (policy.epoch() != epoch || tokens.current()?.sessionId != session.sessionId) return null
            val result = when (conversation) {
                is ApiResult.Failure -> conversation
                is ApiResult.Success ->
                    when {
                        item.kind == OutboxEntity.KIND_PHOTO ->
                            item.photo()?.let {
                                chat.sendPhoto(conversation.value, item.idempotencyKey, it.mediaId, session)
                            } ?: run {
                                policy.writeIfCurrent(epoch) { dao.delete(key) }
                                return SendOutcome.Rejected(ApiError.Storage)
                            }
                        help == null -> chat.send(conversation.value, item.idempotencyKey, item.payload, session)
                        else -> chat.sendHelp(conversation.value, item.idempotencyKey, help.body, help.location, session)
                    }
            }
            var outcome: SendOutcome? = null
            policy.writeIfCurrent(epoch) {
                val now = clock.millis()
                outcome = when {
                    result is ApiResult.Success -> {
                        dao.finish(key, OutboxState.SENT, null, now, json.encodeToString(MessageDto.serializer(), result.value))
                        SendOutcome.Sent(result.value)
                    }
                    result is ApiResult.Failure && result.error.isRetryable -> {
                        if (item.attemptCount >= MAX_ATTEMPTS) {
                            dao.finish(key, OutboxState.FAILED, "Gave up after $MAX_ATTEMPTS attempts.", now)
                            SendOutcome.Failed
                        } else {
                            dao.finish(key, OutboxState.QUEUED, result.error.toString(), now)
                            SendOutcome.Queued
                        }
                    }
                    result is ApiResult.Failure && result.error.requiresUpgrade -> {
                        dao.finish(key, OutboxState.FAILED, "Update the app before retrying this message.", now)
                        SendOutcome.Failed
                    }
                    else -> {
                        val error = (result as ApiResult.Failure).error
                        val keep = item.kind == OutboxEntity.KIND_ARRIVED
                        if (keep) dao.finish(key, OutboxState.FAILED, NOT_ACCEPTED, now)
                        when {
                            !result.isNotFound -> if (!keep) dao.delete(key)
                            item.kind == OutboxEntity.KIND_PHOTO -> dao.delete(key)
                            conversation is ApiResult.Failure -> dao.deleteFamily(item.familyId)
                            conversation is ApiResult.Success -> dao.deleteConversation(item.familyId, conversation.value)
                        }
                        SendOutcome.Rejected(error)
                    }
                }
            }
            return outcome ?: SendOutcome.Rejected((result as? ApiResult.Failure)?.error ?: ApiError.Unauthorized)
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                if (claimed) policy.writeIfCurrent(epoch) { dao.finish(key, OutboxState.QUEUED, null, clock.millis()) }
            }
            throw error
        }
    }

    /**
     * The check-in half of Arrived. A refused one stays as FAILED so it shows "not sent"; a 404 here may be a
     * removed place, so it purges nothing (leaving the Family is found by the chat half and the family list).
     */
    private suspend fun deliverCheckIn(item: OutboxEntity, epoch: Long, session: AccessToken): SendOutcome? {
        val key = item.idempotencyKey
        val input = runCatching { json.decodeFromString(CheckInPayload.serializer(), item.payload).input }.getOrNull()
            ?: run {
                policy.writeIfCurrent(epoch) { dao.delete(key) }
                return SendOutcome.Rejected(ApiError.Storage)
            }
        val result = places.checkIn(item.familyId, input, session)
        var outcome: SendOutcome? = null
        policy.writeIfCurrent(epoch) {
            val now = clock.millis()
            when (result) {
                is ApiResult.Success -> dao.finish(
                    key, OutboxState.SENT, null, now, json.encodeToString(CheckInEvent.serializer(), result.value),
                )
                is ApiResult.Failure -> {
                    val error = result.error
                    if (error.isRetryable && item.attemptCount < MAX_ATTEMPTS) {
                        dao.finish(key, OutboxState.QUEUED, error.toString(), now)
                        outcome = SendOutcome.Queued
                    } else {
                        val reason = when {
                            error.isRetryable -> "Gave up after $MAX_ATTEMPTS attempts."
                            error.requiresUpgrade -> "Update the app before retrying this check-in."
                            else -> NOT_ACCEPTED
                        }
                        dao.finish(key, OutboxState.FAILED, reason, now)
                        outcome = SendOutcome.Failed
                    }
                }
            }
        }
        return outcome
    }

    companion object {
        private const val NOT_ACCEPTED = "The server did not accept it."
        const val MAX_ATTEMPTS = 8
        const val STUCK_SENDING_MS = 60_000L
        const val SENT_RETENTION_MS = 24 * 60 * 60_000L

        private val CHAT_KINDS = setOf(
            OutboxEntity.KIND_MESSAGE, OutboxEntity.KIND_HELP, OutboxEntity.KIND_PHOTO, OutboxEntity.KIND_ARRIVED,
        )

        const val UNRESOLVED_GROUP = ""
    }
}

internal val ApiError.isRetryable: Boolean
    get() = this == ApiError.Network ||
        (this is ApiError.Unexpected && status != null && (status >= 500 || (status == 404 && code == null)))

internal val ApiError.requiresUpgrade: Boolean
    get() = this == ApiError.AppUpdateRequired || (this is ApiError.Unexpected && status == 410)
