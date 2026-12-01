package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.Outbox
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxFiles
import com.familyconnect.app.core.outbox.OutboxHandler
import com.familyconnect.app.core.outbox.OutboxResult
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.MomentPlaceDto
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A comment not stored by the server yet: queued, being sent, or [failed] and waiting for the user. */
internal data class PendingComment(val requestId: String, val body: String, val failed: Boolean)

/** A photo of a queued moment: already uploaded ([mediaId]) or still to upload ([jpeg]). */
internal class QueuedPhoto(val mediaId: String?, val jpeg: ByteArray)

/**
 * Comments and moments written offline go through the F21 outbox with their `requestId` as the key, so
 * they survive a killed process and every retry is the same command (#38).
 */
internal interface MomentsOutbox {
    fun pendingComments(momentId: String): Flow<List<PendingComment>>
    suspend fun addComment(momentId: String, requestId: String, body: String)

    /** Queues a moment. [request] carries the requestId, caption and place; its media ids are ignored. */
    suspend fun post(familyId: String, request: CreateMomentRequest, photos: List<QueuedPhoto>)
    suspend fun retry(requestId: String)
    suspend fun discard(requestId: String)
}

@Serializable
internal data class CommentPayload(val momentId: String, val body: String)

/** One photo slot of a queued moment: a file to upload, replaced by its media id once uploaded. */
@Serializable
internal data class PhotoSlot(val path: String? = null, val mediaId: String? = null)

@Serializable
internal data class MomentPayload(val familyId: String, val caption: String?, val place: MomentPlaceDto?, val photos: List<PhotoSlot>)

internal class MomentsOutboxImpl @Inject constructor(
    private val outbox: Outbox,
    private val files: OutboxFiles,
    private val json: Json,
) : MomentsOutbox {
    override fun pendingComments(momentId: String) = outbox.observe(commentScope(momentId)).map { rows ->
        rows.filter { it.kind == MomentCommentHandler.KIND }.map { row ->
            PendingComment(row.key, json.decodeFromString(CommentPayload.serializer(), row.payload).body, row.state == OutboxState.FAILED)
        }
    }

    override suspend fun addComment(momentId: String, requestId: String, body: String) =
        outbox.enqueue(MomentCommentHandler.KIND, requestId, commentScope(momentId), json.encodeToString(CommentPayload.serializer(), CommentPayload(momentId, body)))

    override suspend fun post(familyId: String, request: CreateMomentRequest, photos: List<QueuedPhoto>) {
        val slots = photos.mapIndexed { i, photo ->
            photo.mediaId?.let { PhotoSlot(mediaId = it) } ?: PhotoSlot(path = files.write("${request.requestId}-$i", photo.jpeg))
        }
        val payload = MomentPayload(familyId, request.caption, request.place, slots)
        outbox.enqueue(MomentPostHandler.KIND, request.requestId, "moments:$familyId", json.encodeToString(MomentPayload.serializer(), payload))
    }

    override suspend fun retry(requestId: String) = outbox.retry(requestId)

    override suspend fun discard(requestId: String) = outbox.discard(requestId)

    private fun commentScope(momentId: String) = "comments:$momentId"
}

/** Sends a queued comment with its requestId, so a retry never adds it twice. */
internal class MomentCommentHandler @Inject constructor(
    private val repository: MomentsRepository,
    private val json: Json,
) : OutboxHandler {
    override val kind = KIND

    override suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit): OutboxResult {
        val payload = json.decodeFromString(CommentPayload.serializer(), entry.payload)
        return when (val result = repository.addComment(payload.momentId, entry.key, payload.body)) {
            is ApiResult.Success -> OutboxResult.Sent
            is ApiResult.Failure -> Outbox.result(result.error)
        }
    }

    companion object {
        const val KIND = "moment.comment"
    }
}

/** Uploads each photo of a queued moment once, then creates it with its requestId. */
internal class MomentPostHandler @Inject constructor(
    private val repository: MomentsRepository,
    private val files: OutboxFiles,
    private val json: Json,
) : OutboxHandler {
    override val kind = KIND

    override suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit): OutboxResult {
        var payload = json.decodeFromString(MomentPayload.serializer(), entry.payload)
        payload.photos.forEachIndexed { i, slot ->
            if (slot.mediaId != null) return@forEachIndexed
            val jpeg = slot.path?.let { files.read(it) } ?: return OutboxResult.Failed(PHOTO_MISSING)
            when (val uploaded = repository.uploadPhoto(payload.familyId, jpeg)) {
                is ApiResult.Failure -> return Outbox.result(uploaded.error)
                is ApiResult.Success -> {
                    payload = payload.copy(photos = payload.photos.toMutableList().also { it[i] = slot.copy(mediaId = uploaded.value) })
                    savePayload(json.encodeToString(MomentPayload.serializer(), payload))
                }
            }
        }
        val request = CreateMomentRequest(entry.key, payload.photos.mapNotNull { it.mediaId }, payload.caption, payload.place)
        return when (val result = repository.create(payload.familyId, request)) {
            is ApiResult.Success -> OutboxResult.Sent
            is ApiResult.Failure -> Outbox.result(result.error)
        }
    }

    override suspend fun cleanUp(entry: OutboxEntity) {
        json.decodeFromString(MomentPayload.serializer(), entry.payload).photos.mapNotNull { it.path }.forEach { files.delete(it) }
    }

    companion object {
        const val KIND = "moment.create"
        const val PHOTO_MISSING = "PHOTO_MISSING"
    }
}
