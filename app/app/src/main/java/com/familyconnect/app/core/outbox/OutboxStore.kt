package com.familyconnect.app.core.outbox

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

internal enum class OutboxState { QUEUED, SENDING, SENT, FAILED }

@Entity(tableName = "sync_outbox", indices = [Index("familyId"), Index("state"), Index("targetId")])
internal data class OutboxEntity(
    @PrimaryKey val idempotencyKey: String,
    val kind: String,
    val familyId: String,
    val targetId: String,
    val payload: String,
    val state: OutboxState,
    val attemptCount: Int,
    val lastError: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    @ColumnInfo(defaultValue = "'v1'") val apiVersion: String = "v1",
    @ColumnInfo(defaultValue = "'0.1.0'") val appVersion: String = "0.1.0",
    val sentMessageJson: String? = null,
    @ColumnInfo(defaultValue = "''") val ownerUserId: String = "",
) {
    companion object {
        const val KIND_MESSAGE = "MESSAGE"
        const val KIND_MOMENT = "MOMENT"

        /** A HELP chat message (F20); the payload is JSON with the text and the optional location. */
        const val KIND_HELP = "HELP"

        /** A PHOTO chat message (F18); the payload is JSON with the media id. */
        const val KIND_PHOTO = "PHOTO"

        /**
         * The check-in half of an Arrived tap (F26); the payload is JSON with the request and the place name,
         * `targetId` is the key of its chat half.
         */
        const val KIND_CHECKIN = "CHECKIN"

        /** The chat half of an Arrived tap: a text message that is kept as FAILED, never dropped, when refused. */
        const val KIND_ARRIVED = "ARRIVED"
    }
}

@Dao
internal interface OutboxDao {
    @Query("SELECT * FROM sync_outbox WHERE idempotencyKey = :key")
    suspend fun find(key: String): OutboxEntity?

    @Query("SELECT * FROM sync_outbox WHERE idempotencyKey = :key")
    fun observe(key: String): Flow<OutboxEntity?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: OutboxEntity)

    /** One transaction: all rows are stored or none. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<OutboxEntity>)

    @Query("SELECT * FROM sync_outbox WHERE state = 'QUEUED' ORDER BY createdAtEpochMs")
    suspend fun queued(): List<OutboxEntity>

    @Query("SELECT * FROM sync_outbox WHERE kind IN ('MESSAGE', 'HELP', 'PHOTO', 'ARRIVED') AND targetId = :conversationId ORDER BY createdAtEpochMs")
    fun messages(conversationId: String): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM sync_outbox WHERE kind = 'MOMENT' AND familyId = :familyId ORDER BY createdAtEpochMs")
    fun moments(familyId: String): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM sync_outbox WHERE kind = 'HELP' AND familyId = :familyId ORDER BY createdAtEpochMs DESC, idempotencyKey")
    fun helpMessages(familyId: String): Flow<List<OutboxEntity>>

    @Query(
        "SELECT * FROM sync_outbox WHERE kind IN ('CHECKIN', 'ARRIVED') AND familyId = :familyId " +
            "ORDER BY createdAtEpochMs DESC, idempotencyKey",
    )
    fun arrivals(familyId: String): Flow<List<OutboxEntity>>

    @Query(
        "UPDATE sync_outbox SET state = 'SENDING', attemptCount = attemptCount + 1, updatedAtEpochMs = :now " +
            "WHERE idempotencyKey = :key AND state = 'QUEUED'",
    )
    suspend fun claim(key: String, now: Long): Int

    @Query(
        "UPDATE sync_outbox SET state = :state, lastError = :error, updatedAtEpochMs = :now, sentMessageJson = :messageJson " +
            "WHERE idempotencyKey = :key AND state = 'SENDING'",
    )
    suspend fun finish(key: String, state: OutboxState, error: String?, now: Long, messageJson: String? = null)

    @Query("UPDATE sync_outbox SET payload = :payload WHERE idempotencyKey = :key AND state = 'SENDING'")
    suspend fun updatePayload(key: String, payload: String)

    @Query("UPDATE sync_outbox SET targetId = :targetId WHERE idempotencyKey = :key AND state = 'SENDING'")
    suspend fun updateTarget(key: String, targetId: String)

    @Query("SELECT payload FROM sync_outbox WHERE kind = :kind")
    suspend fun payloads(kind: String): List<String>

    @Query("SELECT payload FROM sync_outbox WHERE kind = :kind AND familyId = :familyId")
    suspend fun payloads(kind: String, familyId: String): List<String>

    @Query(
        "UPDATE sync_outbox SET state = 'QUEUED', attemptCount = 0, lastError = NULL, updatedAtEpochMs = :now " +
            "WHERE idempotencyKey = :key AND state = 'FAILED'",
    )
    suspend fun requeue(key: String, now: Long)

    @Query("UPDATE sync_outbox SET lastError = :reason, updatedAtEpochMs = :now WHERE idempotencyKey = :key AND state = 'FAILED'")
    suspend fun updateFailure(key: String, reason: String, now: Long)

    @Query("UPDATE sync_outbox SET state = 'QUEUED' WHERE state = 'SENDING' AND updatedAtEpochMs < :before")
    suspend fun requeueStuck(before: Long)

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE state IN ('QUEUED', 'SENDING')")
    suspend fun unsettledCount(): Int

    /** A sent check-in stays while its chat half is not sent: the two are shown together. */
    @Query(
        "DELETE FROM sync_outbox WHERE state = 'SENT' AND updatedAtEpochMs < :before AND NOT (kind = 'CHECKIN' " +
            "AND targetId IN (SELECT idempotencyKey FROM sync_outbox WHERE state != 'SENT'))",
    )
    suspend fun deleteSentBefore(before: Long)

    @Query("DELETE FROM sync_outbox WHERE idempotencyKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM sync_outbox WHERE familyId = :familyId")
    suspend fun deleteFamily(familyId: String)

    @Query("DELETE FROM sync_outbox WHERE kind IN ('MESSAGE', 'HELP', 'PHOTO') AND familyId = :familyId AND targetId = :conversationId")
    suspend fun deleteConversation(familyId: String, conversationId: String)
}
