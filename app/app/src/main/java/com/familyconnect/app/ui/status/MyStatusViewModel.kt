package com.familyconnect.app.ui.status

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.annotation.StringRes
import com.familyconnect.app.R
import com.familyconnect.app.api.family.MemberStatusRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class StatusDuration(@StringRes val labelResId: Int) {
    ONE_HOUR(R.string.status_duration_one_hour),
    FOUR_HOURS(R.string.status_duration_four_hours),
    END_OF_DAY(R.string.status_duration_end_of_day),
    ;

    fun ttlSeconds(now: ZonedDateTime): Int {
        val seconds = when (this) {
            ONE_HOUR -> Duration.ofHours(1).seconds
            FOUR_HOURS -> Duration.ofHours(4).seconds
            END_OF_DAY -> Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).seconds
        }
        return seconds.coerceIn(MIN_TTL_SECONDS, MAX_TTL_SECONDS).toInt()
    }
}

internal sealed interface StatusExpiry {
    data class After(val duration: StatusDuration) : StatusExpiry
    data class At(val dateTime: LocalDateTime) : StatusExpiry

    fun ttlSeconds(now: ZonedDateTime): Int? = when (this) {
        is After -> duration.ttlSeconds(now)
        is At -> Duration.between(now, dateTime.atZone(now.zone)).seconds
            .takeIf { it in MIN_TTL_SECONDS..MAX_TTL_SECONDS }
            ?.toInt()
    }
}

private const val MIN_TTL_SECONDS = 60L
private const val MAX_TTL_SECONDS = 86_400L
internal val CUSTOM_EXPIRY_ERROR = UiText(R.string.status_custom_expiry_error)

internal data class StatusPreset(val text: UiText, val emoji: String)

internal val StatusPresets = listOf(
    StatusPreset(UiText(R.string.status_preset_at_school), "🏫"),
    StatusPreset(UiText(R.string.status_preset_on_my_way_home), "🏠"),
    StatusPreset(UiText(R.string.status_preset_in_a_meeting), "💼"),
    StatusPreset(UiText(R.string.status_preset_busy_call_later), "⏳"),
)

internal sealed interface MyStatusUiState {
    data object Loading : MyStatusUiState
    data object NoFamily : MyStatusUiState
    data object Error : MyStatusUiState
    data class Ready(
        val familyId: String,
        val status: QuickStatus?,
        val editing: Boolean = false,
        val saving: Boolean = false,
        val message: UiText? = null,
    ) : MyStatusUiState
}

@HiltViewModel
internal class MyStatusViewModel internal constructor(
    private val repository: MemberStatusRepository,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) : ViewModel() {
    @Inject constructor(repository: MemberStatusRepository, clock: Clock) :
        this(repository, clock, { ZoneId.systemDefault() })

    private val _state = MutableStateFlow<MyStatusUiState>(MyStatusUiState.Loading)
    val state = _state.asStateFlow()
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    init { load(refresh = true) }

    fun load(refresh: Boolean = false) {
        if (loadJob?.isActive == true || saveJob?.isActive == true) return
        val ready = _state.value as? MyStatusUiState.Ready
        if (ready == null) _state.value = MyStatusUiState.Loading
        loadJob = viewModelScope.launch {
            val result = repository.mine(refresh)
            val current = _state.value as? MyStatusUiState.Ready
            _state.value = when (result) {
                is ApiResult.Success -> result.value?.let { mine ->
                    if (current?.familyId == mine.familyId) {
                        current.copy(status = mine.status)
                    } else {
                        MyStatusUiState.Ready(mine.familyId, mine.status)
                    }
                } ?: MyStatusUiState.NoFamily
                is ApiResult.Failure -> current ?: MyStatusUiState.Error
            }
        }
    }

    fun edit() = updateReady { if (it.saving) it else it.copy(editing = true, message = null) }

    fun cancelEdit() = updateReady { if (it.saving) it else it.copy(editing = false, message = null) }

    fun set(text: String, emoji: String, duration: StatusDuration) = set(text, emoji, StatusExpiry.After(duration))

    fun set(text: String, emoji: String, expiry: StatusExpiry) {
        val current = _state.value as? MyStatusUiState.Ready ?: return
        if (current.saving) return
        val body = text.trim()
        val icon = emoji.trim().ifEmpty { null }
        validate(body, icon)?.let { error ->
            _state.value = current.copy(message = error)
            return
        }
        val ttl = expiry.ttlSeconds(ZonedDateTime.ofInstant(clock.instant(), zone()))
        if (ttl == null) {
            _state.value = current.copy(message = CUSTOM_EXPIRY_ERROR)
            return
        }
        mutate(current) { repository.set(current.familyId, body, icon, ttl) }
    }

    fun clear() {
        val current = _state.value as? MyStatusUiState.Ready ?: return
        if (current.saving) return
        mutate(current) { repository.clear(current.familyId).map { null } }
    }

    private fun mutate(current: MyStatusUiState.Ready, call: suspend () -> ApiResult<QuickStatus?>) {
        loadJob?.cancel()
        _state.value = current.copy(saving = true, message = null)
        saveJob = viewModelScope.launch {
            _state.value = when (val result = call()) {
                is ApiResult.Success -> current.copy(status = result.value, editing = false, saving = false, message = null)
                is ApiResult.Failure -> {
                    if ((result.error as? ApiError.Unexpected)?.status == NOT_FOUND) {
                        MyStatusUiState.NoFamily
                    } else {
                        current.copy(saving = false, message = messageFor(result.error))
                    }
                }
            }
        }
    }

    private fun updateReady(change: (MyStatusUiState.Ready) -> MyStatusUiState.Ready) {
        (_state.value as? MyStatusUiState.Ready)?.let { _state.value = change(it) }
    }

    private fun messageFor(error: ApiError): UiText = when (error) {
        is ApiError.Validation -> UiText(R.string.status_error_server_validation)
        ApiError.Network -> UiText(R.string.status_error_offline)
        else -> UiText(R.string.status_error_update_failed)
    }

    companion object {
        private const val NOT_FOUND = 404

        fun validate(text: String, emoji: String?): UiText? = when {
            text.isBlank() -> UiText(R.string.status_error_blank)
            text.length > QuickStatus.MAX_TEXT_LENGTH -> UiText(R.string.status_error_text_length, QuickStatus.MAX_TEXT_LENGTH)
            emoji != null && emoji.length > QuickStatus.MAX_EMOJI_LENGTH -> UiText(R.string.status_error_emoji_length)
            else -> null
        }
    }
}

private inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(value))
    is ApiResult.Failure -> this
}
