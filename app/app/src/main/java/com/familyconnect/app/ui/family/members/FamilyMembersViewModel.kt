package com.familyconnect.app.ui.family.members

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.repository.familyrepository.FamilyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface FamilyMembersUiState {
    data object Loading : FamilyMembersUiState

    data class Content(
        val members: List<FamilyMemberDto>,
        val myUserId: String,
        val dialog: MembersDialog? = null,
        val busy: Boolean = false,
        val message: String? = null,
    ) : FamilyMembersUiState {
        val isOwner: Boolean get() = members.any { it.userId == myUserId && it.role == OWNER }
    }

    data class Error(val message: String, val canRetry: Boolean) : FamilyMembersUiState

    /** The user is no longer in this family and its local data is gone: the screen goes home. */
    data object Left : FamilyMembersUiState
}

internal sealed interface MembersDialog {
    /** [dissolves] when the Owner is the last member: leaving ends the family. */
    data class ConfirmLeave(val dissolves: Boolean) : MembersDialog
    /** The Owner tried to leave while other members remain (`409 OWNER_TRANSFER_REQUIRED`). */
    data object TransferRequired : MembersDialog
    data class ConfirmRemove(val member: FamilyMemberDto) : MembersDialog
    data class ConfirmTransfer(val member: FamilyMemberDto) : MembersDialog
}

private const val OWNER = "OWNER"

/**
 * F02 member list and membership changes (W2-N5): the Owner removes a member or transfers ownership,
 * anyone leaves. Every change asks for confirmation first; the server stays the judge (403/404/409).
 */
@HiltViewModel
internal class FamilyMembersViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState[ARG_FAMILY_ID])
    private val _state = MutableStateFlow<FamilyMembersUiState>(FamilyMembersUiState.Loading)
    val state: StateFlow<FamilyMembersUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retry() {
        if ((_state.value as? FamilyMembersUiState.Error)?.canRetry == true) load()
    }

    fun requestLeave() = openDialog { content ->
        when {
            !content.isOwner -> MembersDialog.ConfirmLeave(dissolves = false)
            content.members.size > 1 -> MembersDialog.TransferRequired
            else -> MembersDialog.ConfirmLeave(dissolves = true)
        }
    }

    fun requestRemove(userId: String) = openDialog { content ->
        content.otherMember(userId)?.takeIf { content.isOwner }?.let { MembersDialog.ConfirmRemove(it) }
    }

    fun requestTransfer(userId: String) = openDialog { content ->
        content.otherMember(userId)?.takeIf { content.isOwner }?.let { MembersDialog.ConfirmTransfer(it) }
    }

    fun dismissDialog() = updateContent { it.copy(dialog = null) }

    fun messageShown() = updateContent { it.copy(message = null) }

    fun confirm() {
        val content = _state.value as? FamilyMembersUiState.Content ?: return
        if (content.busy) return
        val dialog = content.dialog ?: return
        if (dialog is MembersDialog.TransferRequired) return dismissDialog()
        _state.value = content.copy(dialog = null, busy = true)
        viewModelScope.launch {
            when (dialog) {
                is MembersDialog.ConfirmLeave -> leave()
                is MembersDialog.ConfirmRemove -> change(repository.removeMember(familyId, dialog.member.userId))
                is MembersDialog.ConfirmTransfer -> change(repository.transferOwnership(familyId, dialog.member.userId))
                MembersDialog.TransferRequired -> Unit
            }
        }
    }

    private suspend fun leave() {
        when (val result = repository.leave(familyId)) {
            is ApiResult.Success -> _state.value = FamilyMembersUiState.Left
            is ApiResult.Failure -> when {
                result.error.isStatus(404) -> goneFromFamily()
                (result.error as? ApiError.Unexpected)?.code == "OWNER_TRANSFER_REQUIRED" -> {
                    // Someone joined since the list loaded: the Owner must hand over first.
                    refresh(dialog = MembersDialog.TransferRequired)
                }
                else -> failed(result.error)
            }
        }
    }

    /** Remove or transfer succeeded or failed: either way reload, since roles or members may have moved. */
    private suspend fun change(result: ApiResult<Unit>) {
        val message = (result as? ApiResult.Failure)?.error?.let(::actionMessage)
        refresh(message = message)
    }

    private fun load() {
        _state.value = FamilyMembersUiState.Loading
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh(dialog: MembersDialog? = null, message: String? = null) {
        val (members, me) = coroutineScope {
            val members = async { repository.members(familyId) }
            val me = async { repository.currentUserId() }
            members.await() to me.await()
        }
        _state.value = when {
            members is ApiResult.Failure -> {
                if (members.error.isStatus(404)) repository.forgetFamily(familyId)
                members.error.toUiState()
            }
            me is ApiResult.Failure -> me.error.toUiState()
            else -> FamilyMembersUiState.Content(
                members = (members as ApiResult.Success).value,
                myUserId = (me as ApiResult.Success).value,
                dialog = dialog,
                message = message,
            )
        }
    }

    private suspend fun goneFromFamily() {
        repository.forgetFamily(familyId)
        _state.value = FamilyMembersUiState.Left
    }

    private fun failed(error: ApiError) = updateContent { it.copy(busy = false, message = actionMessage(error)) }

    private fun actionMessage(error: ApiError): String = when {
        error is ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
        error.isStatus(403) -> "Only the family owner can do that."
        error.isStatus(404) -> "That member is no longer in this family."
        else -> "Something went wrong. Please try again."
    }

    private fun openDialog(pick: (FamilyMembersUiState.Content) -> MembersDialog?) = updateContent { content ->
        if (content.busy) content else pick(content)?.let { content.copy(dialog = it) } ?: content
    }

    private fun updateContent(transform: (FamilyMembersUiState.Content) -> FamilyMembersUiState.Content) {
        _state.update { if (it is FamilyMembersUiState.Content) transform(it) else it }
    }

    private fun FamilyMembersUiState.Content.otherMember(userId: String) =
        members.firstOrNull { it.userId == userId && it.userId != myUserId }

    private fun ApiError.isStatus(status: Int) = this is ApiError.Unexpected && this.status == status

    private fun ApiError.toUiState(): FamilyMembersUiState.Error = when {
        // Outsiders, removed members and missing families all get the same 404.
        isStatus(404) -> FamilyMembersUiState.Error("You are not a member of this family.", canRetry = false)
        this is ApiError.Network -> FamilyMembersUiState.Error("Couldn't reach the server. Check your connection and try again.", canRetry = true)
        else -> FamilyMembersUiState.Error("Couldn't load the members. Please try again.", canRetry = true)
    }

    companion object {
        const val ARG_FAMILY_ID = "familyId"
    }
}
