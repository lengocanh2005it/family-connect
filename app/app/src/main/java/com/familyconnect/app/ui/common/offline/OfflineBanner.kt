package com.familyconnect.app.ui.common.offline

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ConnectivityObserver
import com.familyconnect.app.ui.common.theme.AppSpacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Whether the device is offline, for the banner of any screen that shows cached data. */
@HiltViewModel
internal class ConnectivityViewModel @Inject constructor(connectivity: ConnectivityObserver) : ViewModel() {
    // Starts as online, so the banner never flashes before the first answer.
    val offline: StateFlow<Boolean> = connectivity.online.map { !it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}

internal object OfflineText {
    const val OFFLINE = "Offline — showing saved data"

    /**
     * Saved data older than this says how old it is (the 2-minute STALE threshold of Section 6.4). It
     * is shown only offline: online, realtime hints and catch-up keep the screen current.
     */
    val STALE_AFTER: Duration = Duration.ofMinutes(2)

    /** The banner line, or null when online. [savedAt] is when the server last answered for this screen. */
    fun banner(offline: Boolean, savedAt: Instant?, now: Instant): String? {
        if (!offline) return null
        val age = savedAt?.let { Duration.between(it, now) }?.takeIf { it > STALE_AFTER } ?: return OFFLINE
        return "$OFFLINE · updated ${ago(age)}"
    }

    fun ago(age: Duration): String = when {
        age.toMinutes() < 60 -> "${age.toMinutes()} min ago"
        age.toHours() < 24 -> "${age.toHours()} h ago"
        else -> "${age.toDays()} d ago"
    }
}

/** "Offline — showing saved data", with the age of [savedAt] once it is stale. Nothing while online. */
@Composable
internal fun OfflineBanner(savedAt: Instant? = null, vm: ConnectivityViewModel = hiltViewModel()) {
    val offline by vm.offline.collectAsStateWithLifecycle()
    val text = OfflineText.banner(offline, savedAt, Instant.now()) ?: return
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small)
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        style = MaterialTheme.typography.labelMedium,
    )
}
