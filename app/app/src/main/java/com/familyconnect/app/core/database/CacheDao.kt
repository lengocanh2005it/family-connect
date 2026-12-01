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
        forgetMoments(familyId)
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

    // Moments (#38, #41)

    /** Every cached feed page of [familyId], newest first. */
    @Query("SELECT * FROM cached_moments WHERE familyId = :familyId AND feedPosition IS NOT NULL ORDER BY feedPosition")
    abstract suspend fun feed(familyId: String): List<CachedMomentEntity>

    @Query("SELECT * FROM cached_moments WHERE id = :momentId")
    abstract suspend fun moment(momentId: String): CachedMomentEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertMomentIfMissing(moment: CachedMomentEntity)

    @Query("UPDATE cached_moments SET json = :json WHERE id = :momentId")
    abstract suspend fun updateMomentJson(momentId: String, json: String)

    /** Saves a moment opened in detail, keeping its place in the feed. */
    @Transaction
    open suspend fun saveMoment(momentId: String, familyId: String, json: String) {
        insertMomentIfMissing(CachedMomentEntity(momentId, familyId, null, json))
        updateMomentJson(momentId, json)
    }

    @Upsert
    protected abstract suspend fun saveMoments(moments: List<CachedMomentEntity>)

    @Query("DELETE FROM cached_moments WHERE familyId = :familyId AND id NOT IN (:keep)")
    protected abstract suspend fun deleteMomentsExcept(familyId: String, keep: Collection<String>)

    @Query("DELETE FROM cached_moment_comments WHERE momentId NOT IN (SELECT id FROM cached_moments)")
    protected abstract suspend fun deleteOrphanComments()

    @Query("DELETE FROM sync_metadata WHERE stream LIKE 'comments:%' AND substr(stream, 10) NOT IN (SELECT id FROM cached_moments)")
    protected abstract suspend fun deleteOrphanCommentCursors()

    /**
     * Replaces the cached feed with its newest page (a first load or a refresh). Older moments go with
     * their comments, so the cache holds what the feed shows and nothing that grew stale.
     */
    @Transaction
    open suspend fun replaceFeed(familyId: String, page: List<CachedMomentEntity>, cursor: String?, nowMillis: Long) {
        deleteMomentsExcept(familyId, page.map { it.id })
        deleteOrphanComments()
        deleteOrphanCommentCursors()
        saveMoments(page.mapIndexed { i, m -> m.copy(feedPosition = i) })
        saveSync(SyncMetadataEntity(SyncStreams.moments(familyId), cursor, nowMillis))
    }

    /** Adds an older page after the cached ones and moves the cursor; the feed keeps its saved-at time. */
    @Transaction
    open suspend fun appendFeed(familyId: String, page: List<CachedMomentEntity>, cursor: String?, nowMillis: Long) {
        val cached = feed(familyId)
        val shown = cached.mapTo(HashSet()) { it.id }
        val start = (cached.lastOrNull()?.feedPosition ?: -1) + 1
        saveMoments(page.filter { it.id !in shown }.mapIndexed { i, m -> m.copy(feedPosition = start + i) })
        val savedAt = sync(SyncStreams.moments(familyId))?.fetchedAtMillis ?: nowMillis
        saveSync(SyncMetadataEntity(SyncStreams.moments(familyId), cursor, savedAt))
    }

    /** Oldest first, in the contract's order. */
    @Query("SELECT * FROM cached_moment_comments WHERE momentId = :momentId ORDER BY createdAt, id")
    abstract suspend fun comments(momentId: String): List<CachedCommentEntity>

    @Upsert
    abstract suspend fun saveComments(comments: List<CachedCommentEntity>)

    @Query("DELETE FROM cached_moment_comments WHERE id = :commentId")
    abstract suspend fun deleteComment(commentId: String)

    @Query("DELETE FROM cached_moment_comments WHERE momentId = :momentId")
    protected abstract suspend fun deleteComments(momentId: String)

    @Transaction
    open suspend fun replaceComments(momentId: String, page: List<CachedCommentEntity>, cursor: String?, nowMillis: Long) {
        deleteComments(momentId)
        saveComments(page)
        saveSync(SyncMetadataEntity(SyncStreams.comments(momentId), cursor, nowMillis))
    }

    @Transaction
    open suspend fun appendComments(momentId: String, page: List<CachedCommentEntity>, cursor: String?, nowMillis: Long) {
        saveComments(page)
        val savedAt = sync(SyncStreams.comments(momentId))?.fetchedAtMillis ?: nowMillis
        saveSync(SyncMetadataEntity(SyncStreams.comments(momentId), cursor, savedAt))
    }

    /** Drops a moment the caller can no longer see (deleted, or 404) with its comments. */
    @Transaction
    open suspend fun forgetMoment(momentId: String) {
        deleteComments(momentId)
        deleteSync(SyncStreams.comments(momentId))
        deleteMoment(momentId)
    }

    @Query("DELETE FROM cached_moments WHERE id = :momentId")
    protected abstract suspend fun deleteMoment(momentId: String)

    /** Drops every cached moment, comment and cursor of a family the caller lost (404, or left it). */
    @Transaction
    open suspend fun forgetMoments(familyId: String) {
        deleteFamilyMoments(familyId)
        deleteOrphanComments()
        deleteOrphanCommentCursors()
        deleteSync(SyncStreams.moments(familyId))
    }

    @Query("DELETE FROM cached_moments WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyMoments(familyId: String)
}
