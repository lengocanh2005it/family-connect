package com.familyconnect.app.core.drafts

internal class FakeDraftDao : DraftDao {
    val moments = mutableMapOf<String, MomentDraftEntity>()
    val messages = mutableMapOf<String, MessageDraftEntity>()
    var failMomentWrites = false

    override suspend fun moment(id: String) = moments[id]
    override suspend fun upsertMoment(draft: MomentDraftEntity) {
        if (failMomentWrites) error("Disk full")
        moments[draft.id] = draft
    }
    override suspend fun deleteMoment(id: String) { moments.remove(id) }
    override suspend fun momentJsons() = moments.values.map { it.json }
    override suspend fun momentJsons(familyId: String) = moments.values.filter { it.familyId == familyId }.map { it.json }
    override suspend fun deleteFamilyMoments(familyId: String) { moments.values.removeAll { it.familyId == familyId } }
    override suspend fun message(conversationId: String) = messages[conversationId]
    override suspend fun upsertMessage(draft: MessageDraftEntity) { messages[draft.conversationId] = draft }
    override suspend fun deleteMessage(conversationId: String) { messages.remove(conversationId) }
    override suspend fun deleteFamilyMessages(familyId: String) { messages.values.removeAll { it.familyId == familyId } }
}
