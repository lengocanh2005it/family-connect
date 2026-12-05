package com.familyconnect.app.ui.home.share

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.PublishResult
import com.familyconnect.app.ui.common.components.LocalAppToastState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Keeps an active share publishing while the signed-in app is in the foreground, whichever screen is shown (F07). */
@HiltViewModel
internal class ForegroundShareUpdatesViewModel @Inject constructor(
    private val sharing: LocationSharingController,
) : ViewModel() {
    val liveShareId: StateFlow<String?> = sharing.state
        .map { state -> (state as? LocationSharingState.Active)?.takeUnless { it.stopPending }?.shareId }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    private var updateJob: Job? = null

    fun publishIfDue(hasPermission: Boolean, precise: Boolean) {
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            if (sharing.publishUpdateIfDue(hasPermission, precise) == PublishResult.ShareEnded) {
                _message.value = "Location sharing has ended."
            }
        }
    }
}

@Composable
internal fun ForegroundShareUpdates(vm: ForegroundShareUpdatesViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val toast = LocalAppToastState.current
    val liveShareId by vm.liveShareId.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let {
            toast.show(it)
            vm.clearMessage()
        }
    }
    LaunchedEffect(liveShareId, lifecycleOwner) {
        if (liveShareId == null) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                fun granted(permission: String) =
                    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                vm.publishIfDue(
                    hasPermission = precise || granted(Manifest.permission.ACCESS_COARSE_LOCATION),
                    precise = precise,
                )
                delay(POLL_MS)
            }
        }
    }
}

private const val POLL_MS = 5_000L
