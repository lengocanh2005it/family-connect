package com.familyconnect.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.dto.NotificationDto

// The offline cache of docs/srs/07-database-design.md Section 7.3. Rows mirror the API DTOs, so a
// cached screen renders like a fresh one. Every table is purged on sign-out (CachePurge).

/** The signed-in profile id, so chat can tell its own messages apart offline. One row (id 0). */
@Entity(tableName = "cached_profile")
data class CachedProfileEntity(@PrimaryKey val id: Int = 0, val userId: String)

/** `GET /families`, in server order ([position]). */
@Entity(tableName = "cached_families")
data class CachedFamilyEntity(@PrimaryKey val id: String, val name: String, val role: String, val position: Int) {
    fun toDto() = MyFamilyResponse(id, name, role)
}

/** `cached_family_members`: the last member list of each family, in server order. */
@Entity(tableName = "cached_family_members", primaryKeys = ["familyId", "userId"])
data class CachedFamilyMemberEntity(
    val familyId: String,
    val userId: String,
    val displayName: String,
    val role: String,
    val position: Int,
) {
    fun toDto() = FamilyMemberResponse(userId, displayName, role)
}

/** The group chat ([peerUserId] null) and DMs of a family. DMs keep the server order (newest first). */
@Entity(tableName = "cached_conversations", indices = [Index("familyId")])
data class CachedConversationEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val type: String,
    val peerUserId: String?,
    val createdAt: String,
    val position: Int,
) {
    fun toDirect() = DirectConversationResponse(id, familyId, type, createdAt, requireNotNull(peerUserId))
}

/** `cached_messages`: messages the server stored, by server id. Rows not sent yet are not cached here. */
@Entity(tableName = "cached_messages", indices = [Index(value = ["conversationId", "createdAt"])])
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val type: String,
    val body: String?,
    val createdAt: String,
    val lat: Double?,
    val lon: Double?,
    val accuracy: Double?,
    val capturedAt: String?,
    val mediaId: String?,
) {
    fun toDto() = MessageResponse(
        id, conversationId, senderId, clientMessageId, type, body, createdAt,
        location = if (lat != null && lon != null && accuracy != null && capturedAt != null) {
            LocationSnapshotDto(lat, lon, accuracy, capturedAt)
        } else {
            null
        },
        mediaId = mediaId,
    )

    companion object {
        fun from(m: MessageResponse) = CachedMessageEntity(
            m.id, m.conversationId, m.senderId, m.clientMessageId, m.type, m.body, m.createdAt,
            m.location?.lat, m.location?.lon, m.location?.accuracy, m.location?.capturedAt, m.mediaId,
        )
    }
}

/** The newest page of the inbox, in server order. */
@Entity(tableName = "cached_notifications")
data class CachedNotificationEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val type: String,
    val entityType: String,
    val entityId: String,
    val parentId: String?,
    val actorId: String?,
    val actorDisplayName: String?,
    val count: Int,
    val latestAt: String,
    val readAt: String?,
    val createdAt: String,
    val position: Int,
) {
    fun toDto() = NotificationDto(
        id, familyId, type, entityType, entityId, parentId, actorId, actorDisplayName, count, latestAt, readAt, createdAt,
    )

    companion object {
        fun from(n: NotificationDto, position: Int) = CachedNotificationEntity(
            n.id, n.familyId, n.type, n.entityType, n.entityId, n.parentId, n.actorId, n.actorDisplayName,
            n.count, n.latestAt, n.readAt, n.createdAt, position,
        )
    }
}

/**
 * `sync_metadata`: one row per cached source ([SyncStreams]). [cursor] is the opaque cursor of a
 * `.../changes` route (docs/contracts/sync.md), null for sources refetched whole. [fetchedAtMillis] is
 * when the server last answered for this source, so the UI can say how old the data is.
 */
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(@PrimaryKey val stream: String, val cursor: String?, val fetchedAtMillis: Long)

/** Keys of [SyncMetadataEntity], named like the streams of docs/contracts/sync.md. */
object SyncStreams {
    const val FAMILIES = "families"
    const val NOTIFICATIONS = "notifications"
    fun messages(conversationId: String) = "messages:$conversationId"
    fun members(familyId: String) = "members:$familyId"
    fun conversations(familyId: String) = "conversations:$familyId"

    /** The cached feed pages of a family; the cursor is the next (older) page's. */
    fun moments(familyId: String) = "moments:$familyId"

    /** The cached comment pages of a moment; the cursor is the next (newer) page's. */
    fun comments(momentId: String) = "comments:$momentId"
}
