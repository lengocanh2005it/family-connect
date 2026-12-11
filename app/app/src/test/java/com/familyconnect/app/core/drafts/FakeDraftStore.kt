package com.familyconnect.app.core.drafts

import kotlinx.coroutines.CompletableDeferred

internal class FakeDraftStore : DraftStore {
    var moment: MomentDraft? = null
    val messages = mutableMapOf<String, String>()
    var currentEpoch = 0L
    var holdWrites = false
    var failMomentWrites = false
    var momentReadGate: CompletableDeferred<Unit>? = null
    var messageReadGate: CompletableDeferred<Unit>? = null
    private var momentSaved = true
    private val held = mutableListOf<() -> Unit>()

    override fun epoch(): Long = currentEpoch

    override suspend fun momentDraft(epoch: Long): MomentDraft? {
        momentReadGate?.await()
        return moment.takeIf { epoch == currentEpoch }
    }

    override fun saveMomentDraft(epoch: Long, draft: MomentDraft) = writeMoment(epoch) { moment = draft }

    override fun clearMomentDraft(epoch: Long) = writeMoment(epoch) { moment = null }

    override suspend fun messageDraft(epoch: Long, conversationId: String): String? {
        val saved = messages[conversationId].takeIf { epoch == currentEpoch }
        messageReadGate?.await()
        return saved
    }

    override fun saveMessageDraft(epoch: Long, familyId: String, conversationId: String, body: String) = write(epoch) {
        if (body.isBlank()) messages.remove(conversationId) else messages[conversationId] = body
    }

    override suspend fun flush(): Boolean {
        held.toList().forEach { it() }
        held.clear()
        return momentSaved
    }

    private fun writeMoment(epoch: Long, block: () -> Unit) {
        val save = {
            momentSaved = epoch == currentEpoch && !failMomentWrites
            if (momentSaved) block()
        }
        if (holdWrites) held += save else save()
    }

    private fun write(epoch: Long, block: () -> Unit) {
        val guarded = { if (epoch == currentEpoch) block() }
        if (holdWrites) held += guarded else guarded()
    }
}
