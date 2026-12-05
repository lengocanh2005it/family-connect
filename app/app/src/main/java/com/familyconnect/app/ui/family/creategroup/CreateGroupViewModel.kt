package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface CreateFamilyState {
    data object Editing : CreateFamilyState
    data object Submitting : CreateFamilyState
    data object Uncertain : CreateFamilyState
    data class Rejected(val message: String, val returnToFamily: Boolean = false) : CreateFamilyState
    data class Created(val familyId: String) : CreateFamilyState
}

@HiltViewModel
internal class CreateGroupViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    val name = savedState.getStateFlow("name", "")
    private val _state = MutableStateFlow<CreateFamilyState>(
        if (savedState.get<String>("requestId") == null) CreateFamilyState.Editing
        else CreateFamilyState.Uncertain,
    )
    val state = _state.asStateFlow()

    fun updateName(value: String) {
        if (_state.value is CreateFamilyState.Editing || _state.value is CreateFamilyState.Rejected) {
            val draft = if (value.length > 256) value.trim() else value
            if (draft.length > 256) return
            savedState["name"] = draft
            _state.value = CreateFamilyState.Editing
        }
    }

    fun startAgain() {
        if (_state.value != CreateFamilyState.Uncertain) return
        savedState["requestId"] = null
        _state.value = CreateFamilyState.Editing
    }

    fun submit() {
        if (_state.value is CreateFamilyState.Submitting || _state.value is CreateFamilyState.Created) return

        val submittedName = name.value.trim()
        if (submittedName.isEmpty() || submittedName.codePointCount(0, submittedName.length) > 60 ||
            '\u0000' in submittedName
        ) {
            _state.value = CreateFamilyState.Rejected("Enter a Family name of 1 to 60 characters.")
            return
        }

        val requestId = savedState.get<String>("requestId") ?: UUID.randomUUID().toString()
        savedState["name"] = submittedName
        savedState["requestId"] = requestId
        _state.value = CreateFamilyState.Submitting
        viewModelScope.launch {
            _state.value = when (val result = repository.create(submittedName, requestId)) {
                is ApiResult.Success -> CreateFamilyState.Created(result.value.id)
                is ApiResult.Failure -> when (val error = result.error) {
                    is ApiError.Validation -> reject("Enter a valid Family name.")
                    is ApiError.Unexpected -> when (error.code) {
                        "REQUEST_ID_CONFLICT" -> reject("This request was used already. Check your Families and try again.")
                        "ALREADY_IN_FAMILY" -> reject(
                            "You already belong to a Family. Open it from your Family list.",
                            returnToFamily = true,
                        )
                        "NOT_FOUND" -> reject("This Family is no longer available.")
                        else -> CreateFamilyState.Uncertain
                    }
                    else -> CreateFamilyState.Uncertain
                }
            }
        }
    }

    private fun reject(message: String, returnToFamily: Boolean = false): CreateFamilyState.Rejected {
        savedState["requestId"] = null
        return CreateFamilyState.Rejected(message, returnToFamily)
    }
}
