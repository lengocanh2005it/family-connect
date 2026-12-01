package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.Outbox
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxFiles
import com.familyconnect.app.core.outbox.OutboxHandler
import com.familyconnect.app.core.outbox.OutboxResult
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatLocation
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A chat message not stored by the server yet: queued, being sent, or [failed] and waiting for the user. */
internal data class PendingMessage(val clientMessageId: String, val content: ChatContent, val failed: Boolean, val error: String?)

/** Chat sends go through the outbox, so they survive going offline and a killed process (F21). */
internal interface ChatOutbox {
    fun pending(conversationId: String): Flow<List<PendingMessage>>

    /** Queues a message. A photo passes its JPEG as [photo]; it is uploaded first, once. */
    suspend fun send(conversationId: String, clientMessageId: String, content: ChatContent, photo: ByteArray? = null)
    suspend fun retry(clientMessageId: String)
    suspend fun discard(clientMessageId: String)
}

/** Outbox payload of [ChatMessageHandler]. [mediaId] is set once the photo is uploaded. */
@Serializable
internal data class ChatOutboxPayload(
    val conversationId: String,
    val body: String? = null,
    val location: LocationSnapshotDto? = null,
    val photoPath: String? = null,
    val mediaId: String? = null,
)

internal class ChatOutboxImpl @Inject constructor(
    private val outbox: Outbox,
    private val files: OutboxFiles,
    private val json: Json,
) : ChatOutbox {
    override fun pending(conversationId: String) = outbox.observe(conversationId).map { rows ->
        rows.filter { it.kind == ChatMessageHandler.KIND }.map { row ->
            val payload = json.decodeFromString(ChatOutboxPayload.serializer(), row.payload)
            PendingMessage(row.key, payload.content(), row.state == OutboxState.FAILED, row.lastError)
        }
    }

    override suspend fun send(conversationId: String, clientMessageId: String, content: ChatContent, photo: ByteArray?) {
        val payload = when (content) {
            is ChatContent.Text -> ChatOutboxPayload(conversationId, body = content.body)
            is ChatContent.Location -> ChatOutboxPayload(conversationId, location = content.location.toDto())
            is ChatContent.Photo -> {
                val path = files.write(clientMessageId, requireNotNull(photo) { "A photo needs its JPEG" })
                ChatOutboxPayload(conversationId, photoPath = path, mediaId = content.mediaId)
            }
            ChatContent.Unsupported -> return
        }
        outbox.enqueue(ChatMessageHandler.KIND, clientMessageId, conversationId, json.encodeToString(ChatOutboxPayload.serializer(), payload))
    }

    override suspend fun retry(clientMessageId: String) = outbox.retry(clientMessageId)

    override suspend fun discard(clientMessageId: String) = outbox.discard(clientMessageId)
}

/** Sends queued chat messages with their clientMessageId, so a retry never stores a second copy. */
internal class ChatMessageHandler @Inject constructor(
    private val repository: ChatRepository,
    private val files: OutboxFiles,
    private val json: Json,
) : OutboxHandler {
    override val kind = KIND

    override suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit): OutboxResult {
        val payload = json.decodeFromString(ChatOutboxPayload.serializer(), entry.payload)
        val conversationId = payload.conversationId
        val result = when {
            payload.body != null -> repository.send(conversationId, entry.key, payload.body)
            payload.location != null -> repository.sendLocation(conversationId, entry.key, payload.location.toModel())
            payload.photoPath != null -> {
                val mediaId = payload.mediaId ?: run {
                    // The photo was deleted from the device before it could be uploaded.
                    val jpeg = files.read(payload.photoPath) ?: return OutboxResult.Failed(PHOTO_MISSING)
                    when (val uploaded = repository.uploadPhoto(conversationId, jpeg)) {
                        is ApiResult.Failure -> return Outbox.result(uploaded.error)
                        is ApiResult.Success -> uploaded.value.also {
                            savePayload(json.encodeToString(ChatOutboxPayload.serializer(), payload.copy(mediaId = it)))
                        }
                    }
                }
                repository.sendPhoto(conversationId, entry.key, mediaId)
            }
            else -> ApiResult.Failure(ApiError.Validation("Empty chat payload"))
        }
        return when (result) {
            is ApiResult.Success -> OutboxResult.Sent
            is ApiResult.Failure -> Outbox.result(result.error)
        }
    }

    override suspend fun cleanUp(entry: OutboxEntity) {
        val path = json.decodeFromString(ChatOutboxPayload.serializer(), entry.payload).photoPath ?: return
        files.delete(path)
    }

    companion object {
        const val KIND = "chat.message"
        const val PHOTO_MISSING = "PHOTO_MISSING"
    }
}

private fun ChatLocation.toDto() = LocationSnapshotDto(lat, lon, accuracyMeters, capturedAt.toString())

private fun LocationSnapshotDto.toModel() = ChatLocation(lat, lon, accuracy, Instant.parse(capturedAt))

private fun ChatOutboxPayload.content(): ChatContent = when {
    body != null -> ChatContent.Text(body)
    location != null -> ChatContent.Location(location.toModel())
    photoPath != null -> ChatContent.Photo(mediaId)
    else -> ChatContent.Unsupported
}
