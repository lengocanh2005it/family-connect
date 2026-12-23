package com.familyconnect.app.ui.help

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.help.HelpDelivery
import com.familyconnect.app.core.help.HelpMessages
import com.familyconnect.app.core.help.HelpRequest
import com.familyconnect.app.core.help.toHelpSnapshot
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.ui.chat.MESSAGE_MAX_LENGTH
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal sealed interface HelpUiState {
    data object Loading : HelpUiState
    data object NoFamily : HelpUiState
    data object LoadError : HelpUiState
    data class Ready(
        val family: MyFamily,
        val text: String = "",
        val location: LocationSnapshotDto? = null,
        val locating: Boolean = false,
        val locationError: UiText? = null,
        val confirming: Boolean = false,
        val sending: Boolean = false,
        val requests: List<HelpRequest> = emptyList(),
        val retryRequest: HelpRequest? = null,
        val notice: UiText? = null,
        val noticeFailed: Boolean = false,
    ) : HelpUiState {
        val canReview: Boolean get() = text.isNotBlank() && text.trim().length <= MESSAGE_MAX_LENGTH &&
            !locating && !sending && retryRequest == null
    }
}

private val STORED_NOTICE = UiText(R.string.help_stored_notice)
private val WAITING_NOTICE = UiText(R.string.help_waiting_notice)
private val FAILED_NOTICE = UiText(R.string.help_failed_notice)

@Serializable
private data class ConfirmedHelpRequest(val familyId: String, val request: HelpRequest)

@HiltViewModel
internal class HelpViewModel @Inject constructor(
    private val families: FamilyRepository,
    private val help: HelpMessages,
    private val fixes: LocationFixSource,
    private val clock: Clock,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow<HelpUiState>(HelpUiState.Loading)
    val state = _state.asStateFlow()
    private var loadJob: Job? = null
    private var locationJob: Job? = null
    private var requestsJob: Job? = null
    private var waitingNoticeId: String? = null

    init { load() }

    fun load() {
        if (loadJob?.isActive == true || _state.value is HelpUiState.Ready) return
        _state.value = HelpUiState.Loading
        loadJob = viewModelScope.launch {
            val family = when (val result = families.list()) {
                is ApiResult.Success -> result.value.singleOrNull().also {
                    if (it == null) _state.value = if (result.value.isEmpty()) HelpUiState.NoFamily else HelpUiState.LoadError
                }
                is ApiResult.Failure -> { _state.value = HelpUiState.LoadError; null }
            } ?: return@launch
            val confirmed = savedState.get<String>("helpConfirmedRequest")?.let {
                Json.decodeFromString(ConfirmedHelpRequest.serializer(), it)
            }?.takeIf { it.familyId == family.id }
            requestsJob?.cancel()
            requestsJob = viewModelScope.launch {
                help.requests(family.id).collect { requests ->
                    val current = _state.value as? HelpUiState.Ready ?: HelpUiState.Ready(
                        family, text = savedState["helpText"] ?: "",
                        retryRequest = confirmed?.request?.copy(delivery = HelpDelivery.FAILED),
                    )
                    val recovered = !current.sending && current.retryRequest?.let { retry ->
                        requests.any { it.clientMessageId == retry.clientMessageId }
                    } == true
                    if (recovered) clearConfirmedDraft()
                    val dropped = current.requests.any { previous ->
                        previous.delivery != HelpDelivery.STORED && requests.none { it.clientMessageId == previous.clientMessageId }
                    }
                    val waitingDelivery = if (current.notice == WAITING_NOTICE) {
                        requests.firstOrNull { it.clientMessageId == waitingNoticeId }?.delivery
                    } else null
                    _state.value = current.copy(
                        text = if (recovered) "" else current.text,
                        location = if (recovered) null else current.location,
                        requests = requests,
                        retryRequest = current.retryRequest.takeUnless { recovered },
                        notice = when {
                            dropped -> UiText(R.string.help_waiting_request_removed)
                            waitingDelivery == HelpDelivery.STORED -> STORED_NOTICE
                            waitingDelivery == HelpDelivery.FAILED -> FAILED_NOTICE
                            else -> current.notice
                        },
                        noticeFailed = dropped || waitingDelivery == HelpDelivery.FAILED || current.noticeFailed,
                    )
                }
            }
        }
    }

    fun updateText(text: String) = edit { current ->
        savedState["helpText"] = text
        current.copy(text = text, notice = null)
    }

    fun captureLocation(precise: Boolean?) {
        val current = _state.value as? HelpUiState.Ready ?: return
        if (current.sending || current.confirming || current.retryRequest != null) return
        locationJob?.cancel()
        if (precise == null) {
            _state.value = current.copy(location = null, locating = false,
                locationError = UiText(R.string.help_location_permission_denied))
            return
        }
        _state.value = current.copy(location = null, locating = true, locationError = null)
        locationJob = viewModelScope.launch {
            val snapshot = try {
                withTimeoutOrNull(15_000) {
                    val fix = fixes.current(precise)
                    val capturedAt = fix.capturedAt ?: clock.instant()
                    val age = Duration.between(capturedAt, clock.instant()).seconds
                    fix.toHelpSnapshot(capturedAt)?.takeIf {
                        age in -300..120 && it.lat.isFinite() && it.lat in -90.0..90.0 &&
                            it.lon.isFinite() && it.lon in -180.0..180.0 && it.accuracy.isFinite() && it.accuracy >= 0
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            updateReady { it.copy(location = snapshot, locating = false,
                locationError = if (snapshot == null) UiText(R.string.help_location_unavailable) else null) }
        }
    }

    fun removeLocation() = edit {
        locationJob?.cancel()
        it.copy(location = null, locating = false, locationError = null)
    }

    fun review() {
        val current = _state.value as? HelpUiState.Ready ?: return
        if (current.canReview) _state.value = current.copy(confirming = true, notice = null)
    }

    fun cancelConfirmation() = updateReady { it.copy(confirming = false) }

    fun confirm() {
        val current = _state.value as? HelpUiState.Ready ?: return
        if (!current.confirming || !current.canReview) return
        send(current, HelpRequest(UUID.randomUUID().toString(), current.text.trim(), current.location, HelpDelivery.WAITING))
    }

    fun retry(clientMessageId: String) {
        val current = _state.value as? HelpUiState.Ready ?: return
        if (current.sending || current.confirming || current.locating) return
        if (current.retryRequest != null && current.retryRequest.clientMessageId != clientMessageId) return
        val request = current.retryRequest?.takeIf { it.clientMessageId == clientMessageId }
            ?: current.requests.firstOrNull { it.clientMessageId == clientMessageId && it.delivery == HelpDelivery.FAILED }
            ?: return
        send(current, request)
    }

    private fun send(current: HelpUiState.Ready, request: HelpRequest) {
        val clearDraft = current.confirming || current.retryRequest?.clientMessageId == request.clientMessageId
        if (clearDraft) savedState["helpConfirmedRequest"] = Json.encodeToString(
            ConfirmedHelpRequest.serializer(), ConfirmedHelpRequest(current.family.id, request),
        )
        _state.value = current.copy(sending = true, confirming = false, notice = null)
        viewModelScope.launch {
            val outcome = try {
                help.send(current.family.id, request.clientMessageId, request.text, request.location)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            updateReady { latest ->
                when (outcome) {
                    is SendOutcome.Rejected -> {
                        if (clearDraft) savedState.remove<String>("helpConfirmedRequest")
                        latest.copy(sending = false, retryRequest = null, noticeFailed = true,
                            notice = when (outcome.error) {
                                ApiError.Unauthorized -> UiText(R.string.help_send_session_expired)
                                ApiError.Storage -> UiText(R.string.help_send_storage_failed)
                                is ApiError.Unexpected -> if (outcome.error.code == "CLIENT_MESSAGE_ID_REUSED") {
                                    UiText(R.string.help_send_id_conflict)
                                } else UiText(R.string.help_send_rejected)
                                else -> UiText(R.string.help_send_rejected)
                        })
                    }
                    null -> latest.copy(sending = false, retryRequest = request.copy(delivery = HelpDelivery.FAILED).takeIf { clearDraft }, noticeFailed = true,
                        notice = UiText(R.string.help_send_unconfirmed))
                    else -> {
                        if (clearDraft) clearConfirmedDraft()
                        waitingNoticeId = request.clientMessageId
                        val alreadyStored = latest.requests.any {
                            it.clientMessageId == request.clientMessageId && it.delivery == HelpDelivery.STORED
                        }
                        latest.copy(text = if (clearDraft) "" else latest.text,
                            location = if (clearDraft) null else latest.location,
                            locationError = if (clearDraft) null else latest.locationError, sending = false, retryRequest = null,
                            noticeFailed = outcome !is SendOutcome.Sent && outcome != SendOutcome.Queued,
                            notice = when (outcome) {
                                is SendOutcome.Sent -> STORED_NOTICE
                                SendOutcome.Queued -> if (alreadyStored) STORED_NOTICE else WAITING_NOTICE
                                else -> FAILED_NOTICE
                            })
                    }
                }
            }
        }
    }

    private fun clearConfirmedDraft() {
        savedState["helpText"] = ""
        savedState.remove<String>("helpConfirmedRequest")
    }

    private fun edit(change: (HelpUiState.Ready) -> HelpUiState.Ready) = updateReady {
        if (it.sending || it.confirming || it.retryRequest != null) it else change(it)
    }

    private fun updateReady(change: (HelpUiState.Ready) -> HelpUiState.Ready) = _state.update {
        if (it is HelpUiState.Ready) change(it) else it
    }
}
