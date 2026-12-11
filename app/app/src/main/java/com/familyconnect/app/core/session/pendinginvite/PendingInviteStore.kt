package com.familyconnect.app.core.session.pendinginvite

import kotlinx.coroutines.flow.Flow

/** Holds at most one invite token handed off from an opened invite link until it is consumed. */
interface PendingInviteStore {
    val token: Flow<String?>
    suspend fun save(token: String)
    suspend fun clear()
    suspend fun take(): String?
}
