package com.familyconnect.app.core.realtime

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** Hints that arrive within this long of the first one are one burst, answered with one refetch. */
internal const val HINT_DEBOUNCE_MS = 300L

/**
 * Emits when a screen should refetch over REST: once per burst of the hints [wanted] picks, and after
 * every [RealtimeEvent.Resync]. The wait starts at the first hint of a burst, so steady traffic cannot
 * postpone the refetch. It emits `Unit` on purpose: a hint says only "go fetch" and its ids are never
 * shown as data (docs/contracts/realtime-hints.md).
 */
internal fun RealtimeHints.refetchSignals(wanted: (RealtimeEvent) -> Boolean): Flow<Unit> = channelFlow {
    val pending = Channel<Unit>(Channel.CONFLATED)
    launch { events.filter { it == RealtimeEvent.Resync || wanted(it) }.collect { pending.send(Unit) } }
    for (first in pending) {
        delay(HINT_DEBOUNCE_MS)
        // Hints that came during the wait are answered by the same refetch.
        pending.tryReceive()
        send(Unit)
    }
}
