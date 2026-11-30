package com.familyconnect.app.testing

import com.familyconnect.app.core.realtime.Hint
import com.familyconnect.app.core.realtime.RealtimeDispatcher
import com.familyconnect.app.core.realtime.RealtimeEvents
import com.familyconnect.app.core.realtime.RefetchReason
import java.time.Instant
import kotlinx.coroutines.flow.MutableSharedFlow

/** Stands in for the socket: tests push hints and "refetch everything" through the real [RealtimeDispatcher]. */
internal class FakeRealtimeEvents : RealtimeEvents {
    override val hints = MutableSharedFlow<Hint>(extraBufferCapacity = 16)
    override val refetchAll = MutableSharedFlow<RefetchReason>(extraBufferCapacity = 16)

    val dispatcher = RealtimeDispatcher(this)

    /** True while a screen is following realtime, so tests can prove collection stops. */
    val hasSubscribers get() = hints.subscriptionCount.value > 0 || refetchAll.subscriptionCount.value > 0

    fun hint(hint: Hint) = check(hints.tryEmit(hint))

    fun ready() = check(refetchAll.tryEmit(RefetchReason.Ready))
}

internal val HINT_AT: Instant = Instant.parse("2026-12-02T08:30:00Z")

internal fun messageHint(conversationId: String, messageId: String, familyId: String = "family-1") =
    Hint.MessageCreated(familyId, conversationId, messageId, HINT_AT)

internal fun notificationHint(id: String = "notification-1") = Hint.NotificationCreated(id, HINT_AT)
