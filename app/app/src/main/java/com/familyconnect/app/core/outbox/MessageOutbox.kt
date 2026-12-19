package com.familyconnect.app.core.outbox

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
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
    /** True for a HELP message (F20); [body] is then its text. */
    val isHelp: Boolean = false,
    /** The media id of a PHOTO message (F18); [body] is then its display text. */
    val mediaId: String? = null,
    val location: LocationSnapshotDto? = null,
)

/** What a queued HELP message carries: stored whole, so a retry sends exactly what the user confirmed. */
@Serializable
internal data class HelpPayload(val body: String, val location: LocationSnapshotDto? = null)

/** What a queued PHOTO message carries: the media id stored after its upload. */
@Serializable
internal data class PhotoPayload(val mediaId: String)

internal interface MessageOutbox {
    suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String): SendOutcome

    /**
     * Queues and sends a HELP message (F20) with the same retry and idempotency as [send]. An id that already
     * holds another text or location is refused with [SendOutcome.Rejected] and the stored entry stays as it was.
     */
    suspend fun sendHelp(
        familyId: String,
        conversationId: String,
        clientMessageId: String,
        body: String,
        location: LocationSnapshotDto?,
    ): SendOutcome

    /**
     * Queues and sends a PHOTO message (F18) for media already uploaded to the Family. The payload keeps the
     * media id, so a retry never uploads again.
     */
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
                    // A help message keeps what the user confirmed: the same id never carries other content,
                    // as on the server (409). A text retry is not checked: the chat resends the bubble's text.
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

    /**
     * Sends to the Family's group conversation without knowing its id yet: the entry is stored first and
     * the conversation is looked up at delivery time, so it can be queued offline before chat was ever opened.
     */
    suspend fun sendToGroup(familyId: String, clientMessageId: String, body: String): SendOutcome =
        send(familyId, UNRESOLVED_GROUP, clientMessageId, body)

    override fun messages(conversationId: String): Flow<List<OutboxMessage>> =
        dao.messages(conversationId).map { items ->
            val owner = tokens.current()?.userId()
            items.filter { it.ownerUserId == owner }.mapNotNull { it.toMessage() }
        }

    /** The caller's own chat entry (text or help) for [clientMessageId], or null. */
    fun message(clientMessageId: String): Flow<OutboxMessage?> = dao.observe(clientMessageId).map { item ->
        item?.takeIf { it.kind in CHAT_KINDS && it.ownerUserId == tokens.current()?.userId() }?.toMessage()
    }

    fun helpMessages(familyId: String): Flow<List<OutboxMessage>> = dao.helpMessages(familyId).map { items ->
        val owner = tokens.current()?.userId()
        items.filter { it.ownerUserId == owner }.mapNotNull { it.toMessage() }
    }

    /** [sendHelp] to the Family's group conversation, looked up at delivery time like [sendToGroup]. */
    suspend fun sendHelpToGroup(familyId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?): SendOutcome =
        sendHelp(familyId, UNRESOLVED_GROUP, clientMessageId, body, location)

    private fun OutboxEntity.sentMessage() = sentMessageJson?.let { json.decodeFromString(MessageDto.serializer(), it) }

    /** Null for a HELP row that cannot be read: it is not shown, and the next delivery attempt drops it. */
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

    /** The payload of a HELP row; null when it cannot be read. */
    private fun OutboxEntity.help(): HelpPayload? =
        runCatching { json.decodeFromString(HelpPayload.serializer(), payload) }.getOrNull()

    /** The payload of a PHOTO row; null when it cannot be read. */
    private fun OutboxEntity.photo(): PhotoPayload? =
        runCatching { json.decodeFromString(PhotoPayload.serializer(), payload) }.getOrNull()

    /** The conversation of [item]; a group message stored before its conversation was known gets it now. */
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
        for (item in dao.queued()) {
            if (attempt(item.idempotencyKey, epoch, session) == SendOutcome.Queued) return false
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
            val help = if (item.kind == OutboxEntity.KIND_HELP) {
                // Never fall back to a text message: an unreadable help row is dropped instead.
                item.help() ?: run {
                    policy.writeIfCurrent(epoch) { dao.delete(key) }
                    return SendOutcome.Rejected(ApiError.Storage)
                }
            } else {
                null
            }
            val conversation = conversationOf(item, epoch)
            // The lookup is a network call: the session may have ended or changed while it ran.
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
                        when {
                            !result.isNotFound -> dao.delete(key)
                            // A photo's 404 may be its expired media, not a closed
                            // conversation: drop that row only, never the others.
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

    companion object {
        const val MAX_ATTEMPTS = 8
        const val STUCK_SENDING_MS = 60_000L
        const val SENT_RETENTION_MS = 24 * 60 * 60_000L

        /** The kinds that are chat messages, as in [OutboxDao.messages]. */
        private val CHAT_KINDS = setOf(OutboxEntity.KIND_MESSAGE, OutboxEntity.KIND_HELP, OutboxEntity.KIND_PHOTO)

        /** `targetId` of a group message whose conversation id is not known yet. */
        const val UNRESOLVED_GROUP = ""
    }
}

internal val ApiError.isRetryable: Boolean
    get() = this == ApiError.Network || (this is ApiError.Unexpected && status != null && status >= 500)

internal val ApiError.requiresUpgrade: Boolean
    get() = this == ApiError.AppUpdateRequired || (this is ApiError.Unexpected && status == 410)
