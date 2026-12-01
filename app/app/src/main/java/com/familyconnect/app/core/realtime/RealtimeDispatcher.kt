package com.familyconnect.app.core.realtime

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart

/** What a repository should refetch over REST. */
sealed interface Refetch<out H : Hint> {
    /** After `ready` or a resume: hints may have been missed, so refetch everything visible. */
    data object Everything : Refetch<Nothing>

    /** One change; refetch what the hint's ids point at. */
    data class Changed<H : Hint>(val hint: H) : Refetch<H>
}

/**
 * Hooks for the chat, location, moments and inbox repositories. Each one collects its flow
 * while its data is on screen and refetches over REST; a hint never carries the data itself.
 */
@Singleton
class RealtimeDispatcher @Inject constructor(private val events: RealtimeEvents) {
    /** Refetch `GET /v1/conversations/{conversationId}/messages`. */
    val messages: Flow<Refetch<Hint.MessageCreated>> = refetches()

    /** Refetch `GET /v1/families/{familyId}/locations`. */
    val locations: Flow<Refetch<Hint.LocationUpdated>> = refetches()

    /** Refetch the family's moments feed. */
    val moments: Flow<Refetch<Hint.MomentCreated>> = refetches()

    /** Refetch the inbox. */
    val notifications: Flow<Refetch<Hint.NotificationCreated>> = refetches()

    private inline fun <reified H : Hint> refetches(): Flow<Refetch<H>> = merge(
        events.refetchAll.map { Refetch.Everything },
        events.hints.filterIsInstance<H>().map { Refetch.Changed(it) },
    )
}

/**
 * Hints only reach a screen while it follows realtime, and nothing replays the ones sent while it
 * was stopped (in the back stack, or the app backgrounded before the socket closed). A screen that
 * follows again therefore starts with [Refetch.Everything]; the first follow does not, since the
 * screen's own first load is fresh. Use one instance per ViewModel, on the Main thread.
 */
class RealtimeFollowGap {
    private var followedBefore = false

    fun <H : Hint> catchUp(refetches: Flow<Refetch<H>>): Flow<Refetch<H>> = refetches.onStart {
        if (followedBefore) emit(Refetch.Everything) else followedBefore = true
    }
}
