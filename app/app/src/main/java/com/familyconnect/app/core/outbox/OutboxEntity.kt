package com.familyconnect.app.core.outbox

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * F21 states. A row is deleted once SENT: the stored result lives in the cache (for chat,
 * `cached_messages`), so [OutboxState.SENT] is never read back from the table.
 */
enum class OutboxState { QUEUED, SENDING, SENT, FAILED }

/**
 * `sync_outbox` (Section 7.3): a command waiting to be sent. [key] is its idempotency key, the natural
 * key the server deduplicates on (`clientMessageId`, `requestId`, ...), so every retry is the same
 * command. [scope] groups rows for a screen (for chat, the conversation id). [payload] is the
 * handler's own JSON.
 */
@Entity(tableName = "sync_outbox", indices = [Index("scope")])
data class OutboxEntity(
    @PrimaryKey val key: String,
    val kind: String,
    val scope: String,
    val payload: String,
    val state: OutboxState,
    val attemptCount: Int,
    /** The last error code, kept for a FAILED row so the UI can say why. */
    val lastError: String?,
    val createdAtMillis: Long,
)

@Dao
interface OutboxDao {
    /** Ignores a second command with the same key: it is the same command. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: OutboxEntity)

    @Update
    suspend fun update(entry: OutboxEntity)

    @Query("SELECT * FROM sync_outbox WHERE `key` = :key")
    suspend fun get(key: String): OutboxEntity?

    @Query("DELETE FROM sync_outbox WHERE `key` = :key")
    suspend fun delete(key: String)

    /** Rows still to send, oldest first. SENDING rows are those a killed process left half done. */
    @Query("SELECT * FROM sync_outbox WHERE state IN ('QUEUED', 'SENDING') ORDER BY createdAtMillis, `key`")
    suspend fun due(): List<OutboxEntity>

    /** Rows not sent yet in [scope] (pending and failed), oldest first. */
    @Query("SELECT * FROM sync_outbox WHERE scope = :scope ORDER BY createdAtMillis, `key`")
    fun observe(scope: String): Flow<List<OutboxEntity>>
}
