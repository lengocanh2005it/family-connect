package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
        val message: UiText? = null,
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
    savedState: SavedStateHandle,
    private val repository: FamilyRepository,
    private val actions: FamilyActionStore,
) : ViewModel() {
    private val familyId = savedState.get<String>("familyId")
    private val profileId = actions.currentProfileId()
    private var pendingAction: PendingFamilyAction? = null
    private val _state = MutableStateFlow<FamilyDirectoryState>(FamilyDirectoryState.Loading())
    val state = _state.asStateFlow()
    private var loadJob: Job? = null
    private var mutationJob: Job? = null

    init { load(refresh = false) }

    fun load(refresh: Boolean = true) {
        if (loadJob?.isActive == true || (_state.value.content as? FamilyDirectoryState.Members)?.busy == true) return
        val previous = _state.value.content
        _state.value = FamilyDirectoryState.Loading(previous)
        loadJob = viewModelScope.launch {
            _state.value = try {
                when (val result = repository.list(networkOnly = refresh)) {
                    is ApiResult.Failure -> FamilyDirectoryState.Error(previous)
                    is ApiResult.Success -> if (familyId == null) {
                        FamilyDirectoryState.Families(result.value)
                    } else {
                        val selected = result.value.firstOrNull { it.id == familyId }
                        if (selected == null) FamilyDirectoryState.Unavailable else loadMembers(selected, previous, refresh)
                    }
                }
            } catch (_: IOException) {
                FamilyDirectoryState.Error(previous)
            }
        }
    }

    private suspend fun loadMembers(family: MyFamily, previous: FamilyDirectoryState.Content?, refresh: Boolean): FamilyDirectoryState =
        when (val result = repository.members(family.id, refresh)) {
            is ApiResult.Success -> {
                pendingAction = actions.read(requireProfileId(), family.id)
                FamilyDirectoryState.Members(family, result.value, pending = pendingAction)
            }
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
                reject(current, UiText(R.string.family_action_only_owner_transfer))
                return
            }
            FamilyRole.OWNER -> {
                val eligible = current.members.any {
                    it.userId == transferToUserId && it.role == FamilyRole.MEMBER
                }
                if (!eligible) {
                    reject(current, UiText(R.string.family_action_choose_transfer_member))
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
            reject(current, UiText(R.string.family_action_only_owner_dissolve))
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
            reject(current, UiText(R.string.family_action_only_owner_remove))
            return
        }
        val target = current.members.firstOrNull { it.userId == userId }
        if (target == null || target.role != FamilyRole.MEMBER) {
            reject(current, UiText(R.string.family_action_invalid_removal))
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
        val pending = pendingAction ?: return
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
        val saved = pendingAction
        if (
            saved?.kind == kind &&
            saved.transferToUserId == transferToUserId &&
            saved.targetUserId == targetUserId
        ) {
            saved.requestId?.let { return it }
        }
        return UUID.randomUUID().toString()
    }

    private fun reject(current: FamilyDirectoryState.Members, message: UiText) {
        _state.value = current.copy(message = message)
    }

    private fun mutate(pending: PendingFamilyAction, call: suspend (PendingFamilyAction) -> ApiResult<Unit>) {
        if (mutationJob?.isActive == true) return
        val current = _state.value.content as? FamilyDirectoryState.Members ?: return
        // A refresh started before the mutation must not replace its result.
        loadJob?.cancel()
        _state.value = current.copy(pending = pending, busy = true, message = null)
        mutationJob = viewModelScope.launch {
            try {
                writePending(pending)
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
                                    message = UiText(R.string.family_action_conflict),
                                )
                            }
                            code == "NOT_FOUND" -> {
                                clearPending()
                                _state.value = current.copy(pending = null, busy = false, message = null)
                                load()
                            }
                            definitive -> {
                                clearPending()
                                _state.value = current.copy(pending = null, busy = false, message = messageFor(code))
                            }
                            else -> _state.value = current.copy(
                                pending = pending,
                                busy = false,
                                message = UiText(R.string.family_pending_retry_notice, pending.label),
                            )
                        }
                    }
                }
            } catch (_: IOException) {
                _state.value = current.copy(
                    pending = pendingAction,
                    busy = false,
                    message = UiText(R.string.family_action_storage_unavailable),
                )
            }
        }
    }

    private fun messageFor(code: String?): UiText = when (code) {
        "INVALID_OWNER_TRANSFER" -> UiText(R.string.family_action_only_owner_transfer)
        "OWNER_MUST_TRANSFER_OR_DISSOLVE" -> UiText(R.string.family_action_choose_transfer_or_dissolve)
        "INVALID_MEMBER_REMOVAL" -> UiText(R.string.family_action_owner_cannot_be_removed)
        "FORBIDDEN" -> UiText(R.string.family_action_forbidden)
        else -> UiText(R.string.family_action_failed)
    }

    private fun requireProfileId(): String =
        profileId?.takeIf { it == actions.currentProfileId() }
            ?: throw IOException("Auth Session unavailable")

    private suspend fun writePending(pending: PendingFamilyAction?) {
        actions.write(requireProfileId(), familyId ?: throw IOException("Family unavailable"), pending)
        pendingAction = pending
    }

    private suspend fun clearPending() = writePending(null)

    private companion object {
        val definitiveCodes = setOf(
            "FORBIDDEN",
            "INVALID_OWNER_TRANSFER",
            "OWNER_MUST_TRANSFER_OR_DISSOLVE",
            "INVALID_MEMBER_REMOVAL",
        )
    }
}
