package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.model.ChatLocation
import java.time.Instant

interface ChatRepository {
    suspend fun myUserId(): ApiResult<String>
    suspend fun families(): ApiResult<List<MyFamilyResponse>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberResponse>>
    suspend fun groupConversationId(familyId: String): ApiResult<String>

    /**
     * Display names by user id of the family whose group chat is [conversationId], or null when it is
     * not the group chat of one of the caller's families (a DM). Members are cached per family: [members]
     * refreshes the cache, and [refresh] refetches them here.
     */
    suspend fun groupMemberNames(conversationId: String, refresh: Boolean = false): ApiResult<Map<String, String>?>

    /** The caller's DMs in [familyId], newest first. */
    suspend fun directConversations(familyId: String): ApiResult<List<DirectConversationResponse>>

    /** Get-or-create the one DM with [userId]; returns its conversation id. */
    suspend fun openDirectConversation(familyId: String, userId: String): ApiResult<String>
    suspend fun send(conversationId: String, clientMessageId: String, body: String): ApiResult<MessageResponse>

    /** Sends a LOCATION message (F18). Same idempotency as [send]: retry with the same [clientMessageId]. */
    suspend fun sendLocation(conversationId: String, clientMessageId: String, location: ChatLocation): ApiResult<MessageResponse>

    /**
     * Uploads [jpeg] to the private storage of the family that owns [conversationId] (#32) and
     * returns the media id to send. The server strips EXIF/GPS.
     */
    suspend fun uploadPhoto(conversationId: String, jpeg: ByteArray): ApiResult<String>

    /** Sends a PHOTO message (F18) for an uploaded [mediaId]. Same idempotency as [send]. */
    suspend fun sendPhoto(conversationId: String, clientMessageId: String, mediaId: String): ApiResult<MessageResponse>

    /** The bytes of a chat photo, through the authenticated client. Recent photos are cached in memory. */
    suspend fun photo(mediaId: String): ApiResult<ByteArray>

    /** One page, newest first. Pass the previous page's `nextCursor` for older messages. */
    suspend fun messages(conversationId: String, cursor: String?): ApiResult<MessagePageResponse>

    /**
     * Messages sent or deleted since [since] (docs/contracts/sync.md), oldest change first.
     * Pass null for a snapshot of the whole conversation.
     */
    suspend fun messageChanges(conversationId: String, since: String?): ApiResult<MessageChangesResponse>

    // Offline cache (F21, Section 7.3). Messages the server stored are cached by server id; history
    // pages and confirmed sends are saved on the way through.

    /** The cached messages of [conversationId], oldest first; empty before the first visit. */
    suspend fun cachedMessages(conversationId: String): List<MessageResponse>

    /** The saved sync cursor of [conversationId] (`sync_metadata`), or null before the first catch-up. */
    suspend fun syncCursor(conversationId: String): String?

    /**
     * Saves a catch-up result and its [cursor] in one transaction: upserts [changes] and deletes
     * [removed] (tombstones, or rows a snapshot no longer lists).
     */
    suspend fun saveSyncPage(conversationId: String, changes: List<MessageResponse>, removed: Set<String>, cursor: String)

    /** Forgets the cursor after `SYNC_CURSOR_INVALID`, so the next catch-up takes a snapshot. */
    suspend fun dropSyncCursor(conversationId: String)

    /** When the server last answered for [conversationId] (newest page or catch-up), or null if never. */
    suspend fun cacheSavedAt(conversationId: String): Instant?
}
