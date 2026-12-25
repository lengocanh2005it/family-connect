package com.familyconnect.app.core.cache

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "cached_families")
internal data class CachedFamilyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val role: String,
)

@Entity(tableName = "cached_family_members", primaryKeys = ["familyId", "userId"])
internal data class CachedFamilyMemberEntity(
    val familyId: String,
    val userId: String,
    val displayName: String,
    val role: String,
    val sortOrder: Int,
    val statusText: String? = null,
    val statusEmoji: String? = null,
    val statusExpiresAt: String? = null,
    /** Opaque; changes with every new profile picture. The picture itself is never cached on disk. */
    val avatarVersion: String? = null,
)

internal data class MemberAvatar(val userId: String, val avatarVersion: String)

@Entity(tableName = "cached_conversations", indices = [Index("familyId")])
internal data class CachedConversationEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val type: String,
    val createdAt: String,
    /** The other member of a DIRECT conversation; null for the group. */
    val peerUserId: String? = null,
)

@Entity(
    tableName = "cached_messages",
    primaryKeys = ["conversationId", "clientMessageId"],
    indices = [Index(value = ["conversationId", "createdAt"]), Index("familyId")],
)
internal data class CachedMessageEntity(
    val conversationId: String,
    val clientMessageId: String,
    val familyId: String,
    val serverId: String,
    val senderId: String,
    val type: String,
    val body: String?,
    val createdAt: String,
    val locationJson: String? = null,
    val mediaId: String? = null,
)

@Entity(tableName = "cached_profile")
internal data class CachedProfileEntity(@PrimaryKey val userId: String)

@Entity(tableName = "cached_moments", indices = [Index("familyId")])
internal data class CachedMomentEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val sortOrder: Int,
    val authorId: String,
    val authorName: String,
    val caption: String?,
    val placeName: String?,
    val lat: Double?,
    val lon: Double?,
    val mediaIdsJson: String,
    val momentAtEpochMs: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val reactionCountsJson: String,
    val myReaction: String?,
    val commentCount: Int,
)

@Entity(tableName = "sync_metadata", indices = [Index("familyId")])
internal data class SyncMetadataEntity(
    @PrimaryKey val sourceKey: String,
    val familyId: String?,
    val lastFetchedAtEpochMs: Long,
    val nextCursor: String? = null,
)

internal object CacheKeys {
    const val FAMILIES = "families"
    fun members(familyId: String) = "family_members:$familyId"
    fun groupConversation(familyId: String) = "group_conversation:$familyId"
    fun messages(conversationId: String) = "messages:$conversationId"
    fun moments(familyId: String) = "moments:$familyId"
}
