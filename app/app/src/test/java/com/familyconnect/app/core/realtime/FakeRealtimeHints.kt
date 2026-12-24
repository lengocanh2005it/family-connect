package com.familyconnect.app.core.realtime

import kotlinx.coroutines.flow.MutableSharedFlow

/** A realtime socket a test drives by emitting on [events]. */
internal class FakeRealtimeHints : RealtimeHints {
    override val events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    var reconnects = 0

    override fun reconnect() {
        reconnects++
    }
}
