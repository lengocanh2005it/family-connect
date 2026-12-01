package com.familyconnect.app.testing

import com.familyconnect.app.core.drafts.DraftDao
import com.familyconnect.app.core.drafts.DraftEntity
import com.familyconnect.app.core.drafts.Drafts

/** `drafts` in memory: it outlives a ViewModel, as the Room table outlives the process. */
internal class InMemoryDraftDao : DraftDao {
    val rows = mutableMapOf<String, String>()
    override suspend fun text(key: String) = rows[key]
    override suspend fun save(draft: DraftEntity) { rows[draft.key] = draft.text }
    override suspend fun delete(key: String) { rows -= key }
}

internal fun testDrafts(dao: DraftDao = InMemoryDraftDao()) = Drafts(dao, MutableClock())
