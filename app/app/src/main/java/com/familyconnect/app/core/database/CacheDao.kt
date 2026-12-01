package com.familyconnect.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/** Reads and writes of the offline cache. Every write that replaces a source also stamps its [SyncMetadataEntity]. */
@Dao
abstract class CacheDao {
    @Query("SELECT userId FROM cached_profile WHERE id = 0")
    abstract suspend fun myUserId(): String?

    @Upsert
    abstract suspend fun saveProfile(profile: CachedProfileEntity)

    @Query("SELECT * FROM sync_metadata WHERE stream = :stream")
    abstract suspend fun sync(stream: String): SyncMetadataEntity?

    @Upsert
    abstract suspend fun saveSync(sync: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata WHERE stream = :stream")
    abstract suspend fun deleteSync(stream: String)

    @Query("INSERT OR IGNORE INTO sync_metadata (stream, cursor, fetchedAtMillis) VALUES (:stream, NULL, :nowMillis)")
    protected abstract suspend fun insertSyncIfMissing(stream: String, nowMillis: Long)

    @Query("UPDATE sync_metadata SET fetchedAtMillis = :nowMillis WHERE stream = :stream")
    protected abstract suspend fun stampSync(stream: String, nowMillis: Long)

    /** Records that the server answered for [stream] now, keeping its cursor. */
    @Transaction
    open suspend fun touchSync(stream: String, nowMillis: Long) {
        insertSyncIfMissing(stream, nowMillis)
        stampSync(stream, nowMillis)
    }

    // Families

    @Query("SELECT * FROM cached_families ORDER BY position")
    abstract suspend fun families(): List<CachedFamilyEntity>

    @Query("DELETE FROM cached_families")
    protected abstract suspend fun deleteFamilies()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertFamilies(families: List<CachedFamilyEntity>)

    @Transaction
    open suspend fun replaceFamilies(families: List<CachedFamilyEntity>, nowMillis: Long) {
        deleteFamilies()
        insertFamilies(families)
        saveSync(SyncMetadataEntity(SyncStreams.FAMILIES, null, nowMillis))
    }

    // Members

    @Query("SELECT * FROM cached_family_members WHERE familyId = :familyId ORDER BY position")
    abstract suspend fun members(familyId: String): List<CachedFamilyMemberEntity>

    @Query("DELETE FROM cached_family_members WHERE familyId = :familyId")
    protected abstract suspend fun deleteMembers(familyId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertMembers(members: List<CachedFamilyMemberEntity>)

    @Transaction
    open suspend fun replaceMembers(familyId: String, members: List<CachedFamilyMemberEntity>, nowMillis: Long) {
        deleteMembers(familyId)
        insertMembers(members)
        saveSync(SyncMetadataEntity(SyncStreams.members(familyId), null, nowMillis))
    }

    // Conversations

    @Query("SELECT * FROM cached_conversations WHERE id = :id")
    abstract suspend fun conversation(id: String): CachedConversationEntity?

    @Query("SELECT * FROM cached_conversations WHERE familyId = :familyId AND peerUserId IS NULL")
    abstract suspend fun group(familyId: String): CachedConversationEntity?

    @Query("SELECT * FROM cached_conversations WHERE familyId = :familyId AND peerUserId IS NOT NULL ORDER BY position")
    abstract suspend fun directs(familyId: String): List<CachedConversationEntity>

    @Upsert
    abstract suspend fun saveConversation(conversation: CachedConversationEntity)

    @Query("DELETE FROM cached_conversations WHERE familyId = :familyId AND peerUserId IS NOT NULL")
    protected abstract suspend fun deleteDirects(familyId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertConversations(conversations: List<CachedConversationEntity>)

    @Transaction
    open suspend fun replaceDirects(familyId: String, directs: List<CachedConversationEntity>, nowMillis: Long) {
        deleteDirects(familyId)
        insertConversations(directs)
        saveSync(SyncMetadataEntity(SyncStreams.conversations(familyId), null, nowMillis))
    }

    // Messages

    /** Oldest first, in the contract's order (server time, then id). */
    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY createdAt, id")
    abstract suspend fun messages(conversationId: String): List<CachedMessageEntity>

    @Upsert
    abstract suspend fun saveMessages(messages: List<CachedMessageEntity>)

    @Query("DELETE FROM cached_messages WHERE conversationId = :conversationId AND id IN (:ids)")
    protected abstract suspend fun deleteMessages(conversationId: String, ids: Collection<String>)

    /**
     * Applies one page of `messages/changes` and moves the cursor in the same transaction, so a crash
     * never skips or half-applies a page (docs/contracts/sync.md, "Client algorithm").
     */
    @Transaction
    open suspend fun applyMessageChanges(
        conversationId: String,
        changes: List<CachedMessageEntity>,
        tombstones: Collection<String>,
        cursor: String,
        nowMillis: Long,
    ) {
        saveMessages(changes)
        if (tombstones.isNotEmpty()) deleteMessages(conversationId, tombstones)
        saveSync(SyncMetadataEntity(SyncStreams.messages(conversationId), cursor, nowMillis))
    }

    /** Drops the cached messages and cursor of a conversation the caller can no longer read (404). */
    @Transaction
    open suspend fun forgetConversation(conversationId: String) {
        deleteConversationMessages(conversationId)
        deleteConversation(conversationId)
        deleteSync(SyncStreams.messages(conversationId))
    }

    @Query("DELETE FROM cached_messages WHERE conversationId = :conversationId")
    protected abstract suspend fun deleteConversationMessages(conversationId: String)

    @Query("DELETE FROM cached_conversations WHERE id = :conversationId")
    protected abstract suspend fun deleteConversation(conversationId: String)

    /** Drops everything cached for a family the caller is no longer a member of (Section 8, "member kicked"). */
    @Transaction
    open suspend fun forgetFamily(familyId: String) {
        forgetFamilyMessageCursors(familyId)
        forgetFamilyMessages(familyId)
        deleteFamilyConversations(familyId)
        deleteMembers(familyId)
        deleteFamily(familyId)
        deleteSync(SyncStreams.members(familyId))
        deleteSync(SyncStreams.conversations(familyId))
        deleteFamilyNotifications(familyId)
    }

    @Query(
        "DELETE FROM sync_metadata WHERE stream IN " +
            "(SELECT 'messages:' || id FROM cached_conversations WHERE familyId = :familyId)",
    )
    protected abstract suspend fun forgetFamilyMessageCursors(familyId: String)

    @Query(
        "DELETE FROM cached_messages WHERE conversationId IN " +
            "(SELECT id FROM cached_conversations WHERE familyId = :familyId)",
    )
    protected abstract suspend fun forgetFamilyMessages(familyId: String)

    @Query("DELETE FROM cached_conversations WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyConversations(familyId: String)

    @Query("DELETE FROM cached_families WHERE id = :familyId")
    protected abstract suspend fun deleteFamily(familyId: String)

    @Query("DELETE FROM cached_notifications WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyNotifications(familyId: String)

    // Notifications

    @Query("SELECT * FROM cached_notifications ORDER BY position")
    abstract suspend fun notifications(): List<CachedNotificationEntity>

    @Query("DELETE FROM cached_notifications")
    protected abstract suspend fun deleteNotifications()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertNotifications(notifications: List<CachedNotificationEntity>)

    @Transaction
    open suspend fun replaceNotifications(notifications: List<CachedNotificationEntity>, nowMillis: Long) {
        deleteNotifications()
        insertNotifications(notifications)
        saveSync(SyncMetadataEntity(SyncStreams.NOTIFICATIONS, null, nowMillis))
    }
}
