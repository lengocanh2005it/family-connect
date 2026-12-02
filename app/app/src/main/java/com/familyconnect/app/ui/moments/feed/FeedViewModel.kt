package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.ViewModel
import com.familyconnect.app.model.Moment
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
internal class FeedViewModel @Inject constructor(private val repository: MomentsRepository) : ViewModel() {
    val moments: StateFlow<List<Moment>> = repository.moments

    fun toggleLike(momentId: String) = repository.toggleLike(momentId)
}
