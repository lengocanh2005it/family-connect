package com.familyconnect.app.ui.common.realtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * Runs [follow] (a ViewModel's `followRealtime`) only while this screen is at least STARTED.
 * It is cancelled when the screen goes to the back stack, the app goes to the background or the
 * screen leaves composition, and started again on return, so nothing listens for an unseen screen.
 */
@Composable
internal fun FollowRealtimeEffect(key: Any, follow: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentFollow by rememberUpdatedState(follow)
    LaunchedEffect(owner, key) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { currentFollow() }
    }
}
