package com.familyconnect.app.core.cache

import com.familyconnect.app.core.network.ApiResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

internal open class FakeCacheDao : CacheDao() {
    val familyRows = linkedMapOf<String, CachedFamilyEntity>()
    val memberRows = mutableListOf<CachedFamilyMemberEntity>()
    val conversationRows = linkedMapOf<String, CachedConversationEntity>()
    val messageRows = linkedMapOf<Pair<String, String>, CachedMessageEntity>()
    var profileRow: CachedProfileEntity? = null
    val momentRows = linkedMapOf<String, CachedMomentEntity>()
    val metadataRows = linkedMapOf<String, SyncMetadataEntity>()

    override suspend fun families() = familyRows.values.sortedWith(compareBy({ it.name }, { it.id }))
    override suspend fun deleteFamilies() = familyRows.clear()
    override suspend fun insertFamilies(items: List<CachedFamilyEntity>) = items.forEach { familyRows[it.id] = it }

    override suspend fun cachedFamilyIds(): List<String> = (
        familyRows.keys + memberRows.map { it.familyId } + conversationRows.values.map { it.familyId } +
            messageRows.values.map { it.familyId } + momentRows.values.map { it.familyId } +
            metadataRows.values.mapNotNull { it.familyId }
        ).distinct()

    override suspend fun members(familyId: String) = memberRows.filter { it.familyId == familyId }.sortedBy { it.sortOrder }
    override fun memberAvatars(): Flow<List<MemberAvatar>> =
        flowOf(memberRows.mapNotNull { row -> row.avatarVersion?.let { MemberAvatar(row.userId, it) } }.distinct())
    override suspend fun setAvatarVersion(userId: String, version: String?) {
        memberRows.replaceAll { if (it.userId == userId) it.copy(avatarVersion = version) else it }
    }
    override suspend fun deleteMembers(familyId: String) { memberRows.removeAll { it.familyId == familyId } }
    override suspend fun insertMembers(items: List<CachedFamilyMemberEntity>) {
        items.forEach { item ->
            memberRows.removeAll { it.familyId == item.familyId && it.userId == item.userId }
            memberRows += item
        }
    }

    override suspend fun conversation(familyId: String, type: String) =
        conversationRows.values.firstOrNull { it.familyId == familyId && it.type == type }
    override suspend fun conversation(conversationId: String) = conversationRows[conversationId]
    override suspend fun directConversation(familyId: String, peerUserId: String) =
        conversationRows.values.firstOrNull { it.familyId == familyId && it.peerUserId == peerUserId }
    override suspend fun directConversations(familyId: String) =
        conversationRows.values.filter { it.familyId == familyId && it.peerUserId != null }
    override suspend fun deleteConversationRow(conversationId: String) { conversationRows.remove(conversationId) }
    override suspend fun insertConversation(item: CachedConversationEntity) { conversationRows[item.id] = item }

    override suspend fun messages(conversationId: String) = messageRows.values
        .filter { it.conversationId == conversationId }
        .sortedWith(compareByDescending<CachedMessageEntity> { it.createdAt }.thenByDescending { it.serverId })
    override suspend fun deleteMessages(conversationId: String) { messageRows.values.removeAll { it.conversationId == conversationId } }
    override suspend fun insertMessages(items: List<CachedMessageEntity>) =
        items.forEach { messageRows[it.conversationId to it.clientMessageId] = it }

    override suspend fun myUserId() = profileRow?.userId
    override suspend fun deleteProfile() { profileRow = null }
    override suspend fun insertProfile(item: CachedProfileEntity) { profileRow = item }

    override suspend fun moments(familyId: String) = momentRows.values.filter { it.familyId == familyId }.sortedBy { it.sortOrder }
    override suspend fun deleteMoment(momentId: String) { momentRows.remove(momentId) }
    override suspend fun deleteMoments(familyId: String) { momentRows.values.removeAll { it.familyId == familyId } }
    override suspend fun insertMoments(items: List<CachedMomentEntity>) = items.forEach { momentRows[it.id] = it }

    override suspend fun metadata(sourceKey: String) = metadataRows[sourceKey]
    override suspend fun upsertMetadata(metadata: SyncMetadataEntity) { metadataRows[metadata.sourceKey] = metadata }
    override suspend fun deleteMetadata(sourceKey: String) { metadataRows.remove(sourceKey) }

    override suspend fun invalidateFamilies() {
        metadataRows[CacheKeys.FAMILIES]?.let { upsertMetadata(it.copy(lastFetchedAtEpochMs = -1)) }
    }

    override suspend fun deleteFamily(familyId: String) { familyRows.remove(familyId) }
    override suspend fun deleteFamilyMessages(familyId: String) { messageRows.values.removeAll { it.familyId == familyId } }
    override suspend fun deleteFamilyConversations(familyId: String) { conversationRows.values.removeAll { it.familyId == familyId } }
    override suspend fun deleteFamilyMetadata(familyId: String) { metadataRows.values.removeAll { it.familyId == familyId } }
}

internal class FakeCachePurger(
    private val dao: FakeCacheDao,
    private val policy: CachePolicy,
    private val clearMoments: () -> Unit = {},
) : CachePurger {
    val purgedFamilies = mutableListOf<String>()
    var purgedAll = 0

    override suspend fun purgeAll() {
        purgedAll++
        policy.purge {}
        clearMoments()
    }

    override suspend fun purgeFamily(familyId: String, expectedEpoch: Long?) {
        val purged = policy.purge(expectedEpoch) {
            purgedFamilies += familyId
            dao.purgeFamily(familyId)
        }
        if (purged) clearMoments()
    }
}

internal class MutableClock(var nowMs: Long = 1_000_000L) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    override fun millis() = nowMs
}

internal fun <T> ApiResult<T>.successValue(): T = (this as ApiResult.Success).value
