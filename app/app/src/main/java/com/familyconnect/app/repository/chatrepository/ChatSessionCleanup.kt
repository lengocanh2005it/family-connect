package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.core.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Clears [ChatRepositoryImpl]'s member and family caches whenever the session stops being signed in
 * (sign-out, a rejected refresh), so the next user on this phone never sees the last one's families.
 */
class ChatSessionCleanup(
    private val repository: ChatRepositoryImpl,
    private val sessionStates: Flow<SessionState>,
    private val scope: CoroutineScope,
) {
    fun start(): Job = scope.launch {
        sessionStates
            .map { it == SessionState.SignedIn }
            .distinctUntilChanged()
            .filter { signedIn -> !signedIn }
            .collect { repository.clearCaches() }
    }
}
