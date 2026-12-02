package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.model.Moment
import kotlinx.coroutines.flow.StateFlow

internal interface MomentsRepository {
    val moments: StateFlow<List<Moment>>

    fun toggleLike(momentId: String)

    fun addComment(momentId: String, text: String)
}
