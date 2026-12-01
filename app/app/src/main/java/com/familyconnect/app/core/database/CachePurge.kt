package com.familyconnect.app.core.database

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Deletes every cached row whenever the app is signed out (F21: private data must not outlive the
 * session). It also runs on a cold start without a session, so a purge cut short by a killed process
 * is finished on the next launch.
 */
class CachePurge(
    private val signedOut: Flow<Boolean>,
    private val purge: suspend () -> Unit,
    private val scope: CoroutineScope,
) {
    fun start(): Job = scope.launch {
        signedOut.distinctUntilChanged().filter { it }.collect { purge() }
    }
}
