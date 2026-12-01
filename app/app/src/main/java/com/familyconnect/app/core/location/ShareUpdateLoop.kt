package com.familyconnect.app.core.location

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.LocationFix
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * F07 / W3-H5: while a share is active, sends a fresh fix every [UpdatePolicy] interval.
 * The caller runs it only while the app is in the foreground and cancels it when the app leaves;
 * nothing here keeps the process alive (that is F24).
 *
 * Samples are never queued: a tick that fails is dropped and the next tick sends a newer fix.
 * The share ends locally on stop, expiry, 404 or 410; [ShareSessionRepository.activeShare] turns null
 * and the loop goes idle until the next share.
 */
@Singleton
internal class ShareUpdateLoop(
    private val sessions: ShareSessionRepository,
    private val policy: UpdatePolicy,
    private val clock: Clock,
    private val timeSource: TimeSource,
    private val mode: ShareSendMode = ShareSendMode.FIXED_INTERVAL,
) {
    @Inject constructor(sessions: ShareSessionRepository, policy: UpdatePolicy, clock: Clock, mode: ShareSendMode) :
        this(sessions, policy, clock, TimeSource.Monotonic, mode)

    private class LastSent(val shareId: String, val at: TimeMark, val capturedAt: Instant)

    /** Survives leaving and re-entering the app, so returning after a while sends at once. */
    private var lastSent: LastSent? = null

    /** Suspends until cancelled. A share saved before process death starts once the map restores it. */
    suspend fun run() {
        sessions.activeShare.collectLatest { share ->
            when {
                share == null -> Unit
                mode == ShareSendMode.ADAPTIVE -> publishAdaptively(share, AdaptiveSendController())
                else -> publishWhileActive(share)
            }
        }
    }

    /**
     * F29 (#100): observe every [AdaptiveSendController.nextObservationDelay] and publish only the fixes the
     * controller picks. A new controller per share, so no state leaks between sessions. Failed sends are not
     * queued; the controller waits its retry spacing and sends a newer fix.
     */
    private suspend fun publishAdaptively(share: ActiveShare, controller: AdaptiveSendController) {
        val started = timeSource.markNow()
        while (true) {
            delay(controller.nextObservationDelay().toMillis())
            if (!share.expiresAt.isAfter(clock.instant())) {
                sessions.expire(share.id)
                return
            }
            val fix = freshFix(share.id)
            val now = started.elapsedNow().inWholeMilliseconds
            val decision = controller.onFix(now, fix?.lat, fix?.lon, fix?.accuracyMeters)
            if (fix == null || !decision.send) continue
            val acknowledged = sessions.publish(fix) is ApiResult.Success
            controller.onResult(now, fix.lat, fix.lon, fix.accuracyMeters, acknowledged)
            if (acknowledged) lastSent = LastSent(share.id, timeSource.markNow(), fix.capturedAt)
        }
    }

    private suspend fun publishWhileActive(share: ActiveShare) {
        var failures = 0
        var wait = firstWait(share.id, policy.next(UNKNOWN).interval)
        while (true) {
            delay(wait.toMillis())
            if (!share.expiresAt.isAfter(clock.instant())) {
                sessions.expire(share.id)
                return
            }
            val fix = freshFix(share.id)
            val interval = policy.next(UpdateInputs(null, null, fix?.accuracyMeters?.toFloat())).interval
            wait = interval
            if (fix == null) continue
            when (sessions.publish(fix)) {
                is ApiResult.Success -> {
                    failures = 0
                    lastSent = LastSent(share.id, timeSource.markNow(), fix.capturedAt)
                }
                // 404/410 already ended the share in the repository; this coroutine is cancelled next.
                is ApiResult.Failure -> wait = backoff(interval, ++failures)
            }
        }
    }

    /**
     * The start flow sends the first fix itself, so a share this process has not sent to yet waits one interval.
     * After the app was in the background, the wait counts from the last send (and may be zero).
     */
    private fun firstWait(shareId: String, interval: Duration): Duration {
        val last = lastSent?.takeIf { it.shareId == shareId } ?: return interval
        val elapsed = last.at.elapsedNow().toJavaDuration()
        return if (elapsed >= interval) Duration.ZERO else interval - elapsed
    }

    /** Null when there is no fix (permission off, GPS off, timeout) or it is not newer than the last one sent. */
    private suspend fun freshFix(shareId: String): LocationFix? {
        val fix = try {
            sessions.currentFix()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
        val last = lastSent?.takeIf { it.shareId == shareId } ?: return fix
        return fix.takeIf { it.capturedAt.isAfter(last.capturedAt) }
    }

    /** Doubles the interval per failure in a row, capped so a recovered network is noticed within [MAX_BACKOFF]. */
    private fun backoff(interval: Duration, failures: Int): Duration {
        val doubled = interval.multipliedBy(1L shl failures.coerceAtMost(MAX_DOUBLINGS))
        return if (doubled > MAX_BACKOFF) maxOf(interval, MAX_BACKOFF) else doubled
    }

    companion object {
        /** Senders should send at least every 90 s so receivers still see FRESH (2 minutes, Section 6.4). */
        val MAX_BACKOFF: Duration = Duration.ofSeconds(90)
        private const val MAX_DOUBLINGS = 6
        private val UNKNOWN = UpdateInputs(null, null, null)
    }
}
