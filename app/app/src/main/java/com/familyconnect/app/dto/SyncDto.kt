package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors the sync envelope of api/src/shared/sync.dto.ts (W3-B6, docs/contracts/sync.md).

/** `SyncTombstoneDto`: an item to delete from the local cache. Unknown ids are ignored. */
@Serializable
data class SyncTombstone(val id: String, val deletedAt: String)

/** `GET /v1/conversations/{id}/messages/changes` (`MessageChangesResponseDto`). */
@Serializable
data class MessageChangesResponse(
    /** Upsert by id, oldest change first. */
    val changes: List<MessageResponse>,
    val tombstones: List<SyncTombstone>,
    /** Opaque. Store it and send it as `since` next time; never parse it. */
    val nextCursor: String,
    /** True when more changes are waiting: call again right away. */
    val hasMore: Boolean,
)
