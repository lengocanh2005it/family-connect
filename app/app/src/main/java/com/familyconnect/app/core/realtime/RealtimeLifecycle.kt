package com.familyconnect.app.core.realtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the socket open only while the user is signed in and the app is in the foreground.
 * Each time both become true (sign-in, app resume) it also asks for a full refetch.
 */
class RealtimeLifecycle(
    private val connection: RealtimeConnection,
    private val signedIn: Flow<Boolean>,
    private val foreground: Flow<Boolean>,
    private val scope: CoroutineScope,
) {
    fun start(): Job = scope.launch {
        combine(signedIn, foreground) { signedIn, foreground -> signedIn && foreground }
            .distinctUntilChanged()
            .collect { active ->
                if (active) {
                    connection.connect()
                    connection.requestRefetch(RefetchReason.Resume)
                } else {
                    connection.disconnect()
                }
            }
    }
}
