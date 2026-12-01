package com.familyconnect.app.core.location

import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Counts of one share in one mode, without coordinates (F29 / W3-H7). [foreground] is the time the send
 * loop ran, which is also the time a fixed 30 s loop would have been sending.
 */
internal data class SendLogEntry(
    val shareId: String,
    val mode: ShareSendMode,
    val foreground: Duration = Duration.ZERO,
    val attempts: Int = 0,
    val acknowledged: Int = 0,
    val interval: Duration? = null,
    val reason: String? = null,
) {
    /** What the fixed 30 s baseline would have sent in the same foreground time. */
    val baselineSends: Long get() = foreground.seconds / FixedUpdatePolicy.INTERVAL.seconds
}

/** The current share's send counts, read by Context and exported with "Copy log" for the OS-limits report. */
@Singleton
internal class ShareSendLog @Inject constructor() {
    private val _current = MutableStateFlow<SendLogEntry?>(null)
    val current: StateFlow<SendLogEntry?> = _current.asStateFlow()

    /** Foreground time so far for [shareId] in [mode]; zero for a new share or a new mode. */
    fun foregroundSoFar(shareId: String, mode: ShareSendMode): Duration =
        _current.value?.takeIf { it.shareId == shareId && it.mode == mode }?.foreground ?: Duration.ZERO

    fun observed(shareId: String, mode: ShareSendMode, foreground: Duration, interval: Duration?, reason: String?) = edit(shareId, mode) {
        it.copy(foreground = foreground, interval = interval ?: it.interval, reason = reason ?: it.reason)
    }

    fun sent(shareId: String, mode: ShareSendMode, acknowledged: Boolean) = edit(shareId, mode) {
        it.copy(attempts = it.attempts + 1, acknowledged = it.acknowledged + if (acknowledged) 1 else 0)
    }

    private fun edit(shareId: String, mode: ShareSendMode, change: (SendLogEntry) -> SendLogEntry) {
        _current.update { entry ->
            val base = entry?.takeIf { it.shareId == shareId && it.mode == mode } ?: SendLogEntry(shareId, mode)
            change(base)
        }
    }
}
