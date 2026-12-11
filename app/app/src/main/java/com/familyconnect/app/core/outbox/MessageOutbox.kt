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
)

/** What a queued HELP message carries: stored whole, so a retry sends exactly what the user confirmed. */
@Serializable
internal data class HelpPayload(val body: String, val location: LocationSnapshotDto? = null)

internal interface MessageOutbox {
    suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String): SendOutcome

    /** Queues and sends a HELP message (F20) with the same retry and idempotency as [send]. */
    suspend fun sendHelp(
        familyId: String,
        conversationId: String,
        clientMessageId: String,
        body: String,
        location: LocationSnapshotDto?,
    ): SendOutcome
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

    private suspend fun enqueue(kind: String, familyId: String, conversationId: String, clientMessageId: String, payload: String): SendOutcome {
        val epoch = policy.epoch()
        val session = tokens.current() ?: return SendOutcome.Rejected(ApiError.Unauthorized)
        val owner = session.userId() ?: return SendOutcome.Rejected(ApiError.Unauthorized)
        val now = clock.millis()
        val persisted = withContext(NonCancellable) {
            policy.writeIfCurrent(epoch) {
                val existing = dao.find(clientMessageId)
                when {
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
        return attempt(clientMessageId, epoch, session) ?: if (policy.epoch() == epoch) {
            SendOutcome.Queued
        } else {
            SendOutcome.Rejected(ApiError.Unauthorized)
        }
    }

    override fun messages(conversationId: String): Flow<List<OutboxMessage>> =
        dao.messages(conversationId).map { items ->
            val owner = tokens.current()?.userId()
            items.filter { it.ownerUserId == owner }.mapNotNull {
                val isHelp = it.kind == OutboxEntity.KIND_HELP
                // A HELP row that cannot be read is not shown; the next delivery attempt drops it.
                val body = if (isHelp) it.help()?.body ?: return@mapNotNull null else it.payload
                OutboxMessage(
                    it.idempotencyKey, body, it.state,
                    it.sentMessageJson?.let { raw -> json.decodeFromString(MessageDto.serializer(), raw) },
                    it.lastError.takeIf { _ -> it.state == OutboxState.FAILED },
                    isHelp,
                )
            }
        }

    /** The payload of a HELP row; null when it cannot be read. */
    private fun OutboxEntity.help(): HelpPayload? =
        runCatching { json.decodeFromString(HelpPayload.serializer(), payload) }.getOrNull()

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
            val result = if (item.kind == OutboxEntity.KIND_HELP) {
                // Never fall back to a text message: an unreadable help row is dropped instead.
                val help = item.help() ?: run {
                    policy.writeIfCurrent(epoch) { dao.delete(key) }
                    return SendOutcome.Rejected(ApiError.Storage)
                }
                chat.sendHelp(item.targetId, item.idempotencyKey, help.body, help.location, session)
            } else {
                chat.send(item.targetId, item.idempotencyKey, item.payload, session)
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
                            dao.finish(key, OutboxState.FAILED, "Not sent after $MAX_ATTEMPTS attempts. Tap to retry.", now)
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
                        if (result.isNotFound) dao.deleteFamily(item.familyId) else dao.delete(key)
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
    }
}

internal val ApiError.isRetryable: Boolean
    get() = this == ApiError.Network || (this is ApiError.Unexpected && status != null && status >= 500)

internal val ApiError.requiresUpgrade: Boolean
    get() = this == ApiError.AppUpdateRequired || (this is ApiError.Unexpected && status == 410)
