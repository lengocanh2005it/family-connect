package com.familyconnect.app.ui.help

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
        val locationError: String? = null,
        val confirming: Boolean = false,
        val sending: Boolean = false,
        val requests: List<HelpRequest> = emptyList(),
        val retryRequest: HelpRequest? = null,
        val notice: String? = null,
        val noticeFailed: Boolean = false,
    ) : HelpUiState {
        val canReview: Boolean get() = text.isNotBlank() && text.trim().length <= MESSAGE_MAX_LENGTH &&
            !locating && !sending && retryRequest == null
    }
}

private const val STORED_NOTICE = "Stored on the server. This does not mean anyone has received or read it."
private const val WAITING_NOTICE = "Waiting on this phone. It will retry when connected; delivery is not guaranteed."
private const val FAILED_NOTICE = "Not sent. Automatic retries stopped. Retry the same request from the list."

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
                            dropped -> "Not sent. A waiting request was refused or removed; your family access may have changed."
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
                locationError = "Location permission wasn't granted. Retry or send without a location.")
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
                locationError = if (snapshot == null) "Couldn't get a current location. Turn on Location and retry, or send without it." else null) }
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
                                ApiError.Unauthorized -> "Not sent. Sign in again before asking for help."
                                ApiError.Storage -> "Not sent. The request couldn't be saved on this phone."
                                is ApiError.Unexpected -> if (outcome.error.code == "CLIENT_MESSAGE_ID_REUSED") {
                                    "Not sent. This request id already holds different content. Open family chat to check the original request."
                                } else "Not sent. The request was refused; check your family access before trying again."
                                else -> "Not sent. The request was refused; check your family access before trying again."
                        })
                    }
                    null -> latest.copy(sending = false, retryRequest = request.copy(delivery = HelpDelivery.FAILED).takeIf { clearDraft }, noticeFailed = true,
                        notice = "Couldn't confirm this request. Retry this same request to avoid a duplicate.")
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
