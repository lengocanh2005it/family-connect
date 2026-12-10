package com.familyconnect.app.core.drafts

internal class FakeDraftStore : DraftStore {
    var moment: MomentDraft? = null
    val messages = mutableMapOf<String, String>()

    override suspend fun momentDraft(): MomentDraft? = moment

    override fun saveMomentDraft(draft: MomentDraft) {
        moment = draft
    }

    override fun clearMomentDraft() {
        moment = null
    }

    override suspend fun messageDraft(conversationId: String): String? = messages[conversationId]

    override fun saveMessageDraft(familyId: String, conversationId: String, body: String) {
        if (body.isBlank()) messages.remove(conversationId) else messages[conversationId] = body
    }
}
