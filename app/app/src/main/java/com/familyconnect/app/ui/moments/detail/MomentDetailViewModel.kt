package com.familyconnect.app.ui.moments.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.model.Moment
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
internal class MomentDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: MomentsRepository,
) : ViewModel() {
    private val momentId: String = checkNotNull(savedStateHandle[MOMENT_ID_ARG])

    val moment: StateFlow<Moment?> = repository.moments
        .map { list -> list.firstOrNull { it.id == momentId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repository.moments.value.firstOrNull { it.id == momentId })

    fun toggleLike() = repository.toggleLike(momentId)

    fun sendComment(text: String) = repository.addComment(momentId, text)

    companion object {
        const val MOMENT_ID_ARG = "momentId"
    }
}
