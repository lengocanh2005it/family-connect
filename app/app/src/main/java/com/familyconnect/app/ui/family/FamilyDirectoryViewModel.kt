package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class PendingFamilyActionKind { LEAVE, DISSOLVE, REMOVE }

internal data class PendingFamilyAction(
    val kind: PendingFamilyActionKind,
    val requestId: String? = null,
    val transferToUserId: String? = null,
    val targetUserId: String? = null,
) {
    val label: String
        get() = when (kind) {
            PendingFamilyActionKind.LEAVE -> "Leaving"
            PendingFamilyActionKind.DISSOLVE -> "Dissolving"
            PendingFamilyActionKind.REMOVE -> "Removing a member"
        }
}

internal sealed interface FamilyDirectoryState {
    data class Loading(val previous: Content? = null) : FamilyDirectoryState
    data object Unavailable : FamilyDirectoryState
    data class Error(val previous: Content?) : FamilyDirectoryState
    sealed interface Content : FamilyDirectoryState
    data class Families(val families: List<MyFamily>) : Content
    data class Members(
        val family: MyFamily,
        val members: List<FamilyMember>,
        val pending: PendingFamilyAction? = null,
        val busy: Boolean = false,
        val message: String? = null,
    ) : Content
}

internal val FamilyDirectoryState.content: FamilyDirectoryState.Content?
    get() = when (this) {
        is FamilyDirectoryState.Content -> this
        is FamilyDirectoryState.Loading -> previous
        is FamilyDirectoryState.Error -> previous
        FamilyDirectoryState.Unavailable -> null
    }

@HiltViewModel
internal class FamilyDirectoryViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    private val familyId = savedState.get<String>("familyId")
    private val _state = MutableStateFlow<FamilyDirectoryState>(FamilyDirectoryState.Loading())
    val state = _state.asStateFlow()
    private var loadJob: Job? = null
    private var mutationJob: Job? = null

    init { load() }

    fun load() {
        if (loadJob?.isActive == true) return
        val previous = _state.value.content
        _state.value = FamilyDirectoryState.Loading(previous)
        loadJob = viewModelScope.launch {
            _state.value = when (val result = repository.list()) {
                is ApiResult.Failure -> FamilyDirectoryState.Error(previous)
                is ApiResult.Success -> if (familyId == null) {
                    FamilyDirectoryState.Families(result.value)
                } else {
                    val selected = result.value.firstOrNull { it.id == familyId }
                    if (selected == null) FamilyDirectoryState.Unavailable else loadMembers(selected, previous)
                }
            }
        }
    }

    private suspend fun loadMembers(family: MyFamily, previous: FamilyDirectoryState.Content?): FamilyDirectoryState =
        when (val result = repository.members(family.id)) {
            is ApiResult.Success -> FamilyDirectoryState.Members(
                family,
                result.value,
                pending = readPending(),
            )
            is ApiResult.Failure -> if ((result.error as? ApiError.Unexpected)?.status == 404) {
                FamilyDirectoryState.Unavailable
            } else {
                FamilyDirectoryState.Error(previous)
            }
        }

    fun leave(transferToUserId: String? = null) {
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        when (current.family.role) {
            FamilyRole.MEMBER -> if (transferToUserId != null) {
                reject(current, "Only the Family Owner can transfer ownership.")
                return
            }
            FamilyRole.OWNER -> {
                val eligible = current.members.any {
                    it.userId == transferToUserId && it.role == FamilyRole.MEMBER
                }
                if (!eligible) {
                    reject(current, "Choose another active Member to receive ownership before leaving.")
                    return
                }
            }
        }
        mutate(
            PendingFamilyAction(
                PendingFamilyActionKind.LEAVE,
                requestId = requestIdFor(
                    PendingFamilyActionKind.LEAVE,
                    transferToUserId = transferToUserId,
                ),
                transferToUserId = transferToUserId,
            )
        ) { pending ->
            repository.leave(current.family.id, pending.requestId.orEmpty(), pending.transferToUserId)
        }
    }

    fun dissolve() {
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        if (current.family.role != FamilyRole.OWNER) {
            reject(current, "Only the Family Owner can dissolve the Family.")
            return
        }
        mutate(
            PendingFamilyAction(
                PendingFamilyActionKind.DISSOLVE,
                requestId = requestIdFor(PendingFamilyActionKind.DISSOLVE),
            )
        ) { pending -> repository.dissolve(current.family.id, pending.requestId.orEmpty()) }
    }

    fun removeMember(userId: String) {
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        if (current.family.role != FamilyRole.OWNER) {
            reject(current, "Only the Family Owner can remove a member.")
            return
        }
        val target = current.members.firstOrNull { it.userId == userId }
        if (target == null || target.role != FamilyRole.MEMBER) {
            reject(current, "That member cannot be removed.")
            return
        }
        mutate(
            PendingFamilyAction(
                PendingFamilyActionKind.REMOVE,
                requestId = requestIdFor(
                    PendingFamilyActionKind.REMOVE,
                    targetUserId = userId,
                ),
                targetUserId = userId,
            )
        ) { pending ->
            repository.removeMember(current.family.id, userId, pending.requestId.orEmpty())
        }
    }

    fun retryPending() {
        val pending = readPending() ?: return
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        mutate(pending) {
            when (pending.kind) {
                PendingFamilyActionKind.LEAVE ->
                    repository.leave(current.family.id, pending.requestId.orEmpty(), pending.transferToUserId)
                PendingFamilyActionKind.DISSOLVE ->
                    repository.dissolve(current.family.id, pending.requestId.orEmpty())
                PendingFamilyActionKind.REMOVE ->
                    repository.removeMember(
                        current.family.id,
                        pending.targetUserId.orEmpty(),
                        pending.requestId.orEmpty(),
                    )
            }
        }
    }

    /**
     * Reuses the persisted request ID only for the exact same pending command
     * (kind + transfer target + remove target); any other action gets a fresh
     * UUID so a persisted command is never overwritten under its old ID.
     * The ViewModel serves one Family (route argument), so it is the family.
     */
    private fun requestIdFor(
        kind: PendingFamilyActionKind,
        transferToUserId: String? = null,
        targetUserId: String? = null,
    ): String {
        val saved = readPending()
        if (
            saved?.kind == kind &&
            saved.transferToUserId == transferToUserId &&
            saved.targetUserId == targetUserId
        ) {
            saved.requestId?.let { return it }
        }
        return UUID.randomUUID().toString()
    }

    private fun reject(current: FamilyDirectoryState.Members, message: String) {
        _state.value = current.copy(message = message)
    }

    private fun mutate(pending: PendingFamilyAction, call: suspend (PendingFamilyAction) -> ApiResult<Unit>) {
        if (mutationJob?.isActive == true) return
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        writePending(pending)
        _state.value = current.copy(pending = pending, busy = true, message = null)
        mutationJob = viewModelScope.launch {
            when (val result = call(pending)) {
                is ApiResult.Success -> {
                    clearPending()
                    // Clear pending/busy in the fallback content too, before
                    // refetching: if the refetch fails, Error(previous) must
                    // not resurrect the confirmed mutation as unconfirmed.
                    _state.value = current.copy(pending = null, busy = false, message = null)
                    // No optimistic change: the list is refetched only after a server 204.
                    load()
                }
                is ApiResult.Failure -> {
                    val unexpected = result.error as? ApiError.Unexpected
                    val code = unexpected?.code
                    // Definitive rejections will never succeed on an identical
                    // retry, so they clear the pending command and re-enable
                    // actions; only transient failures (network, 429, 5xx)
                    // stay pending for a same-request retry.
                    val definitive = result.error is ApiError.Validation ||
                        code in definitiveCodes ||
                        ((unexpected?.status ?: 0) in 400..499 && unexpected?.status != 429)
                    when {
                        code == "REQUEST_ID_CONFLICT" -> {
                            clearPending()
                            _state.value = current.copy(
                                pending = null,
                                busy = false,
                                message = "This request was already used. Refresh your Families and try again.",
                            )
                        }
                        code == "NOT_FOUND" -> {
                            clearPending()
                            load()
                        }
                        definitive -> {
                            clearPending()
                            _state.value = current.copy(pending = null, busy = false, message = messageFor(code))
                        }
                        else -> _state.value = current.copy(
                            pending = pending,
                            busy = false,
                            message = "${pending.label} is unconfirmed. You are still in this Family; retry when connected.",
                        )
                    }
                }
            }
        }
    }

    private fun messageFor(code: String?): String = when (code) {
        "INVALID_OWNER_TRANSFER" -> "Only the Family Owner can transfer ownership."
        "OWNER_MUST_TRANSFER_OR_DISSOLVE" -> "Choose another active Member to receive ownership, or dissolve the Family."
        "INVALID_MEMBER_REMOVAL" -> "The Family Owner cannot be removed."
        "FORBIDDEN" -> "Only the Family Owner can do this."
        else -> "The action could not be completed."
    }

    private fun readPending(): PendingFamilyAction? {
        val kind = savedState.get<String>(PENDING_KIND) ?: return null
        val parsed = runCatching { PendingFamilyActionKind.valueOf(kind) }.getOrNull() ?: return null
        return PendingFamilyAction(
            parsed,
            requestId = savedState.get(PENDING_REQUEST_ID),
            transferToUserId = savedState.get(PENDING_TRANSFER),
            targetUserId = savedState.get(PENDING_TARGET),
        )
    }

    private fun writePending(pending: PendingFamilyAction) {
        savedState[PENDING_KIND] = pending.kind.name
        savedState[PENDING_REQUEST_ID] = pending.requestId
        savedState[PENDING_TRANSFER] = pending.transferToUserId
        savedState[PENDING_TARGET] = pending.targetUserId
    }

    private fun clearPending() {
        savedState[PENDING_KIND] = null
        savedState[PENDING_REQUEST_ID] = null
        savedState[PENDING_TRANSFER] = null
        savedState[PENDING_TARGET] = null
    }

    private companion object {
        val definitiveCodes = setOf(
            "FORBIDDEN",
            "INVALID_OWNER_TRANSFER",
            "OWNER_MUST_TRANSFER_OR_DISSOLVE",
            "INVALID_MEMBER_REMOVAL",
        )
        const val PENDING_KIND = "familyPendingKind"
        const val PENDING_REQUEST_ID = "familyPendingRequestId"
        const val PENDING_TRANSFER = "familyPendingTransfer"
        const val PENDING_TARGET = "familyPendingTarget"
    }
}
