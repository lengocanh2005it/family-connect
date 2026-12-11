package com.familyconnect.app.core.realtime

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Hints closer together than this are one burst, answered with one refetch. */
internal const val HINT_DEBOUNCE_MS = 300L

/**
 * Emits when a screen should refetch over REST: once per burst of the hints [wanted] picks, and after
 * every [RealtimeEvent.Resync]. It emits `Unit` on purpose: a hint says only "go fetch" and its ids
 * are never shown as data (docs/contracts/realtime-hints.md).
 */
@OptIn(FlowPreview::class)
internal fun RealtimeHints.refetchSignals(wanted: (RealtimeEvent) -> Boolean): Flow<Unit> =
    events.filter { it == RealtimeEvent.Resync || wanted(it) }.map { }.debounce(HINT_DEBOUNCE_MS)
