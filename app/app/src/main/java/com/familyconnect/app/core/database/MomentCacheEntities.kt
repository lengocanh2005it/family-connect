package com.familyconnect.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.familyconnect.app.dto.CommentResponse

// The Moments part of the offline cache (#38, #41). Purged with the rest on sign-out (CachePurge).

/**
 * `cached_moments`: a moment seen in the feed or opened in detail. [json] is the `MomentResponse` as
 * the API sent it (photos, place and reactions are nested). [feedPosition] is its place in the cached
 * feed pages, newest first; null for a moment only opened in detail.
 */
@Entity(tableName = "cached_moments", indices = [Index(value = ["familyId", "feedPosition"])])
data class CachedMomentEntity(@PrimaryKey val id: String, val familyId: String, val feedPosition: Int?, val json: String)

/** `cached_moment_comments`: the comment pages loaded for a moment, oldest first. */
@Entity(tableName = "cached_moment_comments", indices = [Index(value = ["momentId", "createdAt"])])
data class CachedCommentEntity(
    @PrimaryKey val id: String,
    val momentId: String,
    val authorId: String,
    val body: String,
    val createdAt: String,
    val updatedAt: String,
) {
    fun toDto() = CommentResponse(id, momentId, authorId, body, createdAt, updatedAt)

    companion object {
        fun from(c: CommentResponse) = CachedCommentEntity(c.id, c.momentId, c.authorId, c.body, c.createdAt, c.updatedAt)
    }
}
