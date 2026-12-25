package com.familyconnect.app.core.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
internal abstract class CacheDao {
    @Query("SELECT * FROM cached_families ORDER BY name, id")
    abstract suspend fun families(): List<CachedFamilyEntity>

    @Query("DELETE FROM cached_families")
    protected abstract suspend fun deleteFamilies()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertFamilies(items: List<CachedFamilyEntity>)

    @Transaction
    open suspend fun replaceFamilies(items: List<CachedFamilyEntity>, metadata: SyncMetadataEntity) {
        deleteFamilies()
        insertFamilies(items)
        upsertMetadata(metadata)
    }

    @Query(
        "SELECT id FROM cached_families UNION " +
            "SELECT familyId FROM cached_family_members UNION " +
            "SELECT familyId FROM cached_conversations UNION " +
            "SELECT familyId FROM cached_messages UNION " +
            "SELECT familyId FROM cached_moments UNION " +
            "SELECT familyId FROM sync_metadata WHERE familyId IS NOT NULL",
    )
    abstract suspend fun cachedFamilyIds(): List<String>

    @Query("SELECT * FROM cached_family_members WHERE familyId = :familyId ORDER BY sortOrder")
    abstract suspend fun members(familyId: String): List<CachedFamilyMemberEntity>

    @Query("SELECT DISTINCT userId, avatarVersion FROM cached_family_members WHERE avatarVersion IS NOT NULL")
    abstract fun memberAvatars(): Flow<List<MemberAvatar>>

    @Query("UPDATE cached_family_members SET avatarVersion = :version WHERE userId = :userId")
    abstract suspend fun setAvatarVersion(userId: String, version: String?)

    @Query("DELETE FROM cached_family_members WHERE familyId = :familyId")
    protected abstract suspend fun deleteMembers(familyId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertMembers(items: List<CachedFamilyMemberEntity>)

    @Transaction
    open suspend fun replaceMembers(familyId: String, items: List<CachedFamilyMemberEntity>, metadata: SyncMetadataEntity) {
        deleteMembers(familyId)
        insertMembers(items)
        // The picture belongs to the person: another cached Family must not keep an older version.
        items.forEach { setAvatarVersion(it.userId, it.avatarVersion) }
        // The server archives the direct conversation of a peer who left; a rejoin does not bring it back.
        val present = items.mapTo(HashSet()) { it.userId }
        directConversations(familyId).filter { it.peerUserId !in present }.forEach { deleteConversation(it.id) }
        upsertMetadata(metadata)
    }

    @Query("SELECT * FROM cached_conversations WHERE familyId = :familyId AND type = :type LIMIT 1")
    abstract suspend fun conversation(familyId: String, type: String): CachedConversationEntity?

    @Query("SELECT * FROM cached_conversations WHERE id = :conversationId")
    abstract suspend fun conversation(conversationId: String): CachedConversationEntity?

    @Query("SELECT * FROM cached_conversations WHERE familyId = :familyId AND peerUserId = :peerUserId LIMIT 1")
    abstract suspend fun directConversation(familyId: String, peerUserId: String): CachedConversationEntity?

    @Query("SELECT * FROM cached_conversations WHERE familyId = :familyId AND peerUserId IS NOT NULL")
    protected abstract suspend fun directConversations(familyId: String): List<CachedConversationEntity>

    @Query("DELETE FROM cached_conversations WHERE id = :conversationId")
    protected abstract suspend fun deleteConversationRow(conversationId: String)

    @Transaction
    open suspend fun deleteConversation(conversationId: String) {
        deleteMessages(conversationId)
        deleteMetadata(CacheKeys.messages(conversationId))
        deleteConversationRow(conversationId)
    }

    /** Keeps one direct conversation per peer: a rejoin gets a new one, and the archived one must not come back. */
    @Transaction
    open suspend fun saveDirectConversation(item: CachedConversationEntity) {
        val old = directConversation(item.familyId, requireNotNull(item.peerUserId))
        if (old != null && old.id != item.id) deleteConversation(old.id)
        insertConversation(item)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertConversation(item: CachedConversationEntity)

    @Transaction
    open suspend fun saveConversation(item: CachedConversationEntity, metadata: SyncMetadataEntity) {
        insertConversation(item)
        upsertMetadata(metadata)
    }

    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY createdAt DESC, serverId DESC")
    abstract suspend fun messages(conversationId: String): List<CachedMessageEntity>

    @Query("DELETE FROM cached_messages WHERE conversationId = :conversationId")
    protected abstract suspend fun deleteMessages(conversationId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertMessages(items: List<CachedMessageEntity>)

    @Transaction
    open suspend fun saveMessages(
        conversationId: String,
        items: List<CachedMessageEntity>,
        replace: Boolean,
        metadata: SyncMetadataEntity,
    ) {
        if (replace) deleteMessages(conversationId)
        insertMessages(items)
        upsertMetadata(metadata)
    }

    @Query("SELECT userId FROM cached_profile LIMIT 1")
    abstract suspend fun myUserId(): String?

    @Query("DELETE FROM cached_profile")
    protected abstract suspend fun deleteProfile()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertProfile(item: CachedProfileEntity)

    @Transaction
    open suspend fun saveMyUserId(userId: String) {
        deleteProfile()
        insertProfile(CachedProfileEntity(userId))
    }

    @Query("SELECT * FROM cached_moments WHERE familyId = :familyId ORDER BY sortOrder")
    abstract suspend fun moments(familyId: String): List<CachedMomentEntity>

    @Query("DELETE FROM cached_moments WHERE id = :momentId")
    abstract suspend fun deleteMoment(momentId: String)

    @Query("DELETE FROM cached_moments WHERE familyId = :familyId")
    protected abstract suspend fun deleteMoments(familyId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertMoments(items: List<CachedMomentEntity>)

    @Transaction
    open suspend fun replaceMoments(familyId: String, items: List<CachedMomentEntity>, metadata: SyncMetadataEntity) {
        deleteMoments(familyId)
        insertMoments(items)
        upsertMetadata(metadata)
    }

    @Query("SELECT * FROM sync_metadata WHERE sourceKey = :sourceKey")
    abstract suspend fun metadata(sourceKey: String): SyncMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertMetadata(metadata: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata WHERE sourceKey = :sourceKey")
    abstract suspend fun deleteMetadata(sourceKey: String)

    // Keep the metadata row so invalidated lists can still be read offline.
    @Query("UPDATE sync_metadata SET lastFetchedAtEpochMs = -1 WHERE sourceKey = 'families'")
    abstract suspend fun invalidateFamilies()

    @Query("DELETE FROM cached_families WHERE id = :familyId")
    protected abstract suspend fun deleteFamily(familyId: String)

    @Query("DELETE FROM cached_messages WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyMessages(familyId: String)

    @Query("DELETE FROM cached_conversations WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyConversations(familyId: String)

    @Query("DELETE FROM sync_metadata WHERE familyId = :familyId")
    protected abstract suspend fun deleteFamilyMetadata(familyId: String)

    @Transaction
    open suspend fun purgeFamily(familyId: String) {
        deleteFamilyMessages(familyId)
        deleteFamilyConversations(familyId)
        deleteMembers(familyId)
        deleteMoments(familyId)
        deleteFamilyMetadata(familyId)
        deleteFamily(familyId)
        invalidateFamilies()
    }
}
