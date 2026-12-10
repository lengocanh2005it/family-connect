package com.familyconnect.app.core.drafts

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class MomentDraft(
    val photos: List<DraftPhoto>,
    val selected: Int = 0,
    val caption: String = "",
    val placeWasOn: Boolean = false,
    val familyId: String? = null,
    val requestId: String? = null,
    val pendingRequest: String? = null,
    val uploadedMedia: Map<String, String> = emptyMap(),
)

@Serializable
internal data class DraftPhoto(
    val uri: String,
    val takenAtMillis: Long,
    val rotation: Int = 0,
    val crop: List<Float>? = null,
)

internal fun Json.momentDraftPhotoUris(draftJson: String): List<String> =
    runCatching { decodeFromString(MomentDraft.serializer(), draftJson).photos.map { it.uri } }.getOrDefault(emptyList())

internal interface DraftStore {
    suspend fun momentDraft(): MomentDraft?

    fun saveMomentDraft(draft: MomentDraft)

    fun clearMomentDraft()

    suspend fun messageDraft(conversationId: String): String?

    fun saveMessageDraft(familyId: String, conversationId: String, body: String)
}

@Entity(tableName = "moment_drafts", indices = [Index("familyId")])
internal data class MomentDraftEntity(
    @PrimaryKey val id: String,
    val familyId: String?,
    val json: String,
    val updatedAtEpochMs: Long,
)

@Entity(tableName = "message_drafts", indices = [Index("familyId")])
internal data class MessageDraftEntity(
    @PrimaryKey val conversationId: String,
    val familyId: String,
    val body: String,
    val updatedAtEpochMs: Long,
)

@Dao
internal interface DraftDao {
    @Query("SELECT * FROM moment_drafts WHERE id = :id")
    suspend fun moment(id: String): MomentDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoment(draft: MomentDraftEntity)

    @Query("DELETE FROM moment_drafts WHERE id = :id")
    suspend fun deleteMoment(id: String)

    @Query("SELECT json FROM moment_drafts")
    suspend fun momentJsons(): List<String>

    @Query("SELECT json FROM moment_drafts WHERE familyId = :familyId")
    suspend fun momentJsons(familyId: String): List<String>

    @Query("DELETE FROM moment_drafts WHERE familyId = :familyId")
    suspend fun deleteFamilyMoments(familyId: String)

    @Query("SELECT * FROM message_drafts WHERE conversationId = :conversationId")
    suspend fun message(conversationId: String): MessageDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(draft: MessageDraftEntity)

    @Query("DELETE FROM message_drafts WHERE conversationId = :conversationId")
    suspend fun deleteMessage(conversationId: String)

    @Query("DELETE FROM message_drafts WHERE familyId = :familyId")
    suspend fun deleteFamilyMessages(familyId: String)
}

@Singleton
internal class RoomDraftStore @Inject constructor(
    private val dao: DraftDao,
    private val json: Json,
    private val clock: Clock,
) : DraftStore {
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (task in queue) runCatching { task() }
        }
    }

    override suspend fun momentDraft(): MomentDraft? = inOrder {
        dao.moment(MOMENT_DRAFT_ID)?.let { runCatching { json.decodeFromString(MomentDraft.serializer(), it.json) }.getOrNull() }
    }

    override fun saveMomentDraft(draft: MomentDraft) = enqueue {
        val encoded = json.encodeToString(MomentDraft.serializer(), draft)
        dao.upsertMoment(MomentDraftEntity(MOMENT_DRAFT_ID, draft.familyId, encoded, clock.millis()))
    }

    override fun clearMomentDraft() = enqueue { dao.deleteMoment(MOMENT_DRAFT_ID) }

    override suspend fun messageDraft(conversationId: String): String? = inOrder { dao.message(conversationId)?.body }

    override fun saveMessageDraft(familyId: String, conversationId: String, body: String) = enqueue {
        if (body.isBlank()) dao.deleteMessage(conversationId)
        else dao.upsertMessage(MessageDraftEntity(conversationId, familyId, body, clock.millis()))
    }

    private fun enqueue(task: suspend () -> Unit) {
        queue.trySend(task)
    }

    private suspend fun <T> inOrder(read: suspend () -> T): T {
        val result = CompletableDeferred<T>()
        queue.send { result.completeWith(runCatching { read() }) }
        return result.await()
    }

    private companion object {
        const val MOMENT_DRAFT_ID = "capture"
    }
}
