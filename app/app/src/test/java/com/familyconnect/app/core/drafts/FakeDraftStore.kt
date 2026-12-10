package com.familyconnect.app.core.drafts

internal class FakeDraftStore : DraftStore {
    var moment: MomentDraft? = null
    val messages = mutableMapOf<String, String>()
    var currentEpoch = 0L
    var holdWrites = false
    private val held = mutableListOf<() -> Unit>()

    override fun epoch(): Long = currentEpoch

    override suspend fun momentDraft(epoch: Long): MomentDraft? = moment.takeIf { epoch == currentEpoch }

    override fun saveMomentDraft(epoch: Long, draft: MomentDraft) = write(epoch) { moment = draft }

    override fun clearMomentDraft(epoch: Long) = write(epoch) { moment = null }

    override suspend fun messageDraft(epoch: Long, conversationId: String): String? =
        messages[conversationId].takeIf { epoch == currentEpoch }

    override fun saveMessageDraft(epoch: Long, familyId: String, conversationId: String, body: String) = write(epoch) {
        if (body.isBlank()) messages.remove(conversationId) else messages[conversationId] = body
    }

    override suspend fun flush() {
        held.toList().forEach { it() }
        held.clear()
    }

    private fun write(epoch: Long, block: () -> Unit) {
        val guarded = { if (epoch == currentEpoch) block() }
        if (holdWrites) held += guarded else guarded()
    }
}
