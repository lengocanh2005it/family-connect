package com.familyconnect.app.core.outbox

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.api.moments.CreateMomentRequest
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.userId
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class QueuedPhoto(
    val uri: String,
    val rotation: Int = 0,
    val crop: List<Float>? = null,
    val mediaId: String? = null,
) {
    val photoCrop: PhotoCrop? get() = crop?.takeIf { it.size == 4 }?.let { PhotoCrop(it[0], it[1], it[2], it[3]) }
}

@Serializable
internal data class QueuedMoment(val request: CreateMomentRequest, val photos: List<QueuedPhoto>)

internal data class OutboxMoment(
    val requestId: String,
    val caption: String?,
    val state: OutboxState,
    val failureReason: String?,
    val canRetry: Boolean,
)

internal interface MomentOutbox {
    suspend fun enqueue(familyId: String, moment: QueuedMoment): Boolean
    fun moments(familyId: String): Flow<List<OutboxMoment>>
    suspend fun retry(familyId: String, requestId: String): Boolean
    suspend fun discard(familyId: String, requestId: String): Boolean
}

internal interface MomentDelivery {
    suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken): Boolean
}

internal fun Json.momentPhotoUris(payload: String): List<String> =
    runCatching { decodeFromString(QueuedMoment.serializer(), payload).photos.map { it.uri } }.getOrDefault(emptyList())

@Singleton
internal class RoomMomentOutbox @Inject constructor(
    private val dao: OutboxDao,
    private val uploads: MomentUploadRepository,
    private val photos: CapturePhotoStore,
    private val encoder: UploadPhotoEncoder,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
    private val policy: CachePolicy,
    private val tokens: AccessTokenProvider,
    private val json: Json,
    private val purger: CachePurger,
) : MomentOutbox, MomentDelivery {
    override fun moments(familyId: String): Flow<List<OutboxMoment>> = dao.moments(familyId).map { rows ->
        val owner = tokens.current()?.userId()
        rows.filter { it.ownerUserId == owner }.map { row ->
            val moment = decode(row.payload)
            val recoveryIssue = if (row.state == OutboxState.FAILED) recoveryError(moment) else null
            val reason = if (row.state == OutboxState.FAILED) recoveryIssue ?: row.lastError else null
            OutboxMoment(row.idempotencyKey, moment?.request?.caption, row.state, reason,
                row.state == OutboxState.FAILED && recoveryIssue == null)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun retry(familyId: String, requestId: String): Boolean {
        val epoch = policy.epoch()
        val owner = tokens.current()?.userId() ?: return false
        return withContext(NonCancellable + Dispatchers.IO) {
            var requeued = false
            policy.writeIfCurrent(epoch) {
                val row = dao.find(requestId)?.takeIf { it.isFailedPost(familyId, owner) } ?: return@writeIfCurrent
                val reason = recoveryError(decode(row.payload))
                if (reason != null) {
                    dao.updateFailure(requestId, reason, clock.millis())
                } else {
                    dao.requeue(requestId, clock.millis())
                    scheduler.schedule()
                    requeued = true
                }
            }
            requeued
        }
    }

    override suspend fun discard(familyId: String, requestId: String): Boolean {
        val epoch = policy.epoch()
        val owner = tokens.current()?.userId() ?: return false
        return withContext(NonCancellable + Dispatchers.IO) {
            var removed: OutboxEntity? = null
            policy.writeIfCurrent(epoch) {
                val row = dao.find(requestId)?.takeIf { it.isFailedPost(familyId, owner) } ?: return@writeIfCurrent
                dao.delete(requestId)
                removed = row
            }
            removed?.let { row -> json.momentPhotoUris(row.payload).forEach(photos::delete) }
            removed != null
        }
    }

    private fun OutboxEntity.isFailedPost(familyId: String, owner: String) =
        kind == OutboxEntity.KIND_MOMENT && this.familyId == familyId && ownerUserId == owner && state == OutboxState.FAILED

    private fun decode(payload: String): QueuedMoment? = runCatching {
        json.decodeFromString(QueuedMoment.serializer(), payload)
    }.getOrNull()

    private fun recoveryError(moment: QueuedMoment?): String? = when {
        moment == null || moment.photos.isEmpty() -> UNREADABLE_POST
        moment.photos.any { it.mediaId == null && !photos.exists(it.uri) } -> MISSING_PHOTO
        else -> null
    }

    override suspend fun enqueue(familyId: String, moment: QueuedMoment): Boolean {
        val epoch = policy.epoch()
        val owner = tokens.current()?.userId() ?: return false
        val key = moment.request.requestId
        val now = clock.millis()
        return withContext(NonCancellable) {
            policy.writeIfCurrent(epoch) {
                val existing = dao.find(key)
                when {
                    existing == null -> dao.insert(
                        OutboxEntity(
                            key, OutboxEntity.KIND_MOMENT, familyId, familyId, json.encodeToString(QueuedMoment.serializer(), moment),
                            OutboxState.QUEUED, 0, null, now, now, appVersion = BuildConfig.VERSION_NAME, ownerUserId = owner,
                        ),
                    )
                    existing.state == OutboxState.FAILED -> dao.requeue(key, now)
                }
                scheduler.schedule()
            }
        }
    }

    override suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken): Boolean {
        val key = item.idempotencyKey
        var moment = runCatching { json.decodeFromString(QueuedMoment.serializer(), item.payload) }.getOrNull()
            ?: return settle(item, epoch, OutboxState.FAILED, UNREADABLE_POST)
        for ((index, photo) in moment.photos.withIndex()) {
            if (photo.mediaId != null) continue
            if (!photos.exists(photo.uri)) return settle(item, epoch, OutboxState.FAILED, MISSING_PHOTO)
            val jpeg = try {
                encoder.encode(photo.uri, photo.rotation, photo.photoCrop)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return settle(item, epoch, OutboxState.FAILED, MISSING_PHOTO)
            }
            when (val uploaded = uploads.uploadPhoto(item.familyId, jpeg, session) {}) {
                is ApiResult.Failure -> return failed(item, epoch, uploaded, moment)
                is ApiResult.Success -> {
                    val updated = moment.photos.toMutableList().apply { set(index, photo.copy(mediaId = uploaded.value.id)) }
                    moment = moment.copy(photos = updated)
                    val payload = json.encodeToString(QueuedMoment.serializer(), moment)
                    if (!policy.writeIfCurrent(epoch) { dao.updatePayload(key, payload) }) return false
                }
            }
        }
        val request = moment.request.copy(mediaIds = moment.photos.map { checkNotNull(it.mediaId) })
        return when (val created = uploads.createMoment(item.familyId, request, session)) {
            is ApiResult.Success -> {
                if (policy.writeIfCurrent(epoch) { dao.finish(key, OutboxState.SENT, null, clock.millis()) }) {
                    moment.photos.forEach { photos.delete(it.uri) }
                }
                false
            }
            is ApiResult.Failure -> failed(item, epoch, created, moment)
        }
    }

    private suspend fun failed(item: OutboxEntity, epoch: Long, result: ApiResult.Failure, moment: QueuedMoment): Boolean {
        val error = result.error
        return when {
            error.requiresUpgrade -> settle(item, epoch, OutboxState.FAILED, "Update the app before retrying this post.")
            error.isRetryable && item.attemptCount < RoomMessageOutbox.MAX_ATTEMPTS -> {
                policy.writeIfCurrent(epoch) { dao.finish(item.idempotencyKey, OutboxState.QUEUED, error.toString(), clock.millis()) }
            }
            error.isRetryable -> settle(item, epoch, OutboxState.FAILED, "Not posted after ${RoomMessageOutbox.MAX_ATTEMPTS} attempts.")
            result.isNotFound -> {
                purger.purgeFamily(item.familyId, expectedEpoch = epoch)
                false
            }
            else -> {
                val removed = policy.writeIfCurrent(epoch) {
                    dao.delete(item.idempotencyKey)
                }
                if (removed) moment.photos.forEach { photos.delete(it.uri) }
                false
            }
        }
    }

    private suspend fun settle(item: OutboxEntity, epoch: Long, state: OutboxState, reason: String): Boolean {
        policy.writeIfCurrent(epoch) { dao.finish(item.idempotencyKey, state, reason, clock.millis()) }
        return false
    }

    private companion object {
        const val MISSING_PHOTO = "A photo of this post is no longer on the device. Take it again to post."
        const val UNREADABLE_POST = "This post could not be read. Create it again."
    }
}
