package com.familyconnect.app.core.drafts

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `drafts` (F21, W3-H2): unsent composer text that survives the app being killed. Only text is kept,
 * never a photo, a place or a location, so restoring a draft can never share a location by itself.
 * The table is cleared with the rest of the cache on sign-out.
 */
@Entity(tableName = "drafts")
data class DraftEntity(@PrimaryKey val key: String, val text: String, val updatedAtMillis: Long)

@Dao
interface DraftDao {
    @Query("SELECT text FROM drafts WHERE `key` = :key")
    suspend fun text(key: String): String?

    @Upsert
    suspend fun save(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE `key` = :key")
    suspend fun delete(key: String)
}

/** Reads and writes drafts by key: one per conversation, one for the moment being written. */
@Singleton
class Drafts @Inject constructor(private val dao: DraftDao, private val clock: Clock) {
    /** The saved text, or "" when there is none. */
    suspend fun load(key: String): String = dao.text(key).orEmpty()

    /** Saves [text]; blank text deletes the draft. */
    suspend fun save(key: String, text: String) {
        if (text.isBlank()) dao.delete(key) else dao.save(DraftEntity(key, text, clock.millis()))
    }

    companion object {
        fun message(conversationId: String) = "message:$conversationId"
        const val MOMENT = "moment"
    }
}
