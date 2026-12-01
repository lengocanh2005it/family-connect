package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.familyrepository.FamilyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface CreateFamilyUiState {
    data object Editing : CreateFamilyUiState
    data object Submitting : CreateFamilyUiState
    data class Failed(val message: String) : CreateFamilyUiState
    data class Created(val familyId: String) : CreateFamilyUiState
}

/**
 * F02 create family. One `requestId` per create action: a retry of the same name reuses it,
 * so a lost response or a double tap never creates a second family. The key survives process death.
 */
@HiltViewModel
internal class CreateGroupViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    val name = savedState.getStateFlow(KEY_NAME, "")
    private val _state = MutableStateFlow<CreateFamilyUiState>(CreateFamilyUiState.Editing)
    val state: StateFlow<CreateFamilyUiState> = _state.asStateFlow()

    val canCreate: Boolean get() = name.value.isNotBlank() && _state.value.isIdle()

    fun updateName(value: String) {
        if (!_state.value.isIdle()) return
        val next = value.take(MAX_NAME_LENGTH)
        if (next == name.value) return
        savedState[KEY_NAME] = next
        _state.value = CreateFamilyUiState.Editing
    }

    fun create() {
        if (!canCreate) return
        val trimmed = name.value.trim()
        val requestId = requestIdFor(trimmed)
        _state.value = CreateFamilyUiState.Submitting
        viewModelScope.launch {
            _state.value = when (val result = repository.createFamily(trimmed, requestId)) {
                is ApiResult.Success -> {
                    forgetRequest()
                    CreateFamilyUiState.Created(result.value.id)
                }
                is ApiResult.Failure -> failure(result.error)
            }
        }
    }

    /** Reuse the pending key only for the same trimmed name; a new name is a new create action. */
    private fun requestIdFor(trimmed: String): String {
        val pending = savedState.get<String>(KEY_REQUEST_ID)
        if (pending != null && savedState.get<String>(KEY_REQUEST_NAME) == trimmed) return pending
        return UUID.randomUUID().toString().also {
            savedState[KEY_REQUEST_ID] = it
            savedState[KEY_REQUEST_NAME] = trimmed
        }
    }

    private fun forgetRequest() {
        savedState.remove<String>(KEY_REQUEST_ID)
        savedState.remove<String>(KEY_REQUEST_NAME)
    }

    private fun failure(error: ApiError): CreateFamilyUiState.Failed {
        val code = (error as? ApiError.Unexpected)?.code
        val status = (error as? ApiError.Unexpected)?.status
        // 409 REQUEST_ID_CONFLICT or 404 (the earlier family is gone): this key can never succeed, so drop it.
        if (code == "REQUEST_ID_CONFLICT" || status == 404) forgetRequest()
        return CreateFamilyUiState.Failed(
            when {
                error is ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
                error is ApiError.Validation -> "Use 1 to $MAX_NAME_LENGTH characters for the family name."
                else -> "Couldn't create the family. Please try again."
            },
        )
    }

    private fun CreateFamilyUiState.isIdle() = this is CreateFamilyUiState.Editing || this is CreateFamilyUiState.Failed

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_REQUEST_ID = "create_family_request_id"
        const val KEY_REQUEST_NAME = "create_family_request_name"
        const val MAX_NAME_LENGTH = 60
    }
}
