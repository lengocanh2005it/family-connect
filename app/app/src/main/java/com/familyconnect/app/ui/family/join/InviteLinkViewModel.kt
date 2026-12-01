package com.familyconnect.app.ui.family.join

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Hands the pending invite link code to the signed-in navigation, which opens the join screen with it. */
@HiltViewModel
internal class InviteLinkViewModel @Inject constructor(private val pending: PendingInviteLink) : ViewModel() {
    val code: StateFlow<String?> = pending.code

    fun opened(code: String) = pending.consume(code)
}
