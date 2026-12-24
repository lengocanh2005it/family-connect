package com.familyconnect.app.ui.common.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WifiOff
import com.familyconnect.app.core.network.ConnectivityMonitor
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
internal class OfflineBannerViewModel @Inject constructor(monitor: ConnectivityMonitor) : ViewModel() {
    val isOffline: StateFlow<Boolean> = monitor.isOnline
        .map { online -> !online }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@Composable
internal fun OfflineBanner(modifier: Modifier = Modifier, vm: OfflineBannerViewModel = hiltViewModel()) {
    val offline by vm.isOffline.collectAsStateWithLifecycle()
    OfflineBannerContent(visible = offline, modifier = modifier)
}

@Composable
internal fun OfflineBannerContent(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OFFLINE_BANNER_TAG)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = AppShapes.small,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                Icon(Lucide.WifiOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Column {
                    Text(stringResource(R.string.common_offline_title), style = MaterialTheme.typography.labelLarge)
                    Text(
                        stringResource(R.string.common_offline_detail),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

internal const val OFFLINE_BANNER_TAG = "offline-banner"

@Preview(showBackground = true)
@Composable
private fun OfflineBannerPreview() {
    FamilyConnectTheme { OfflineBannerContent(visible = true, modifier = Modifier.padding(AppSpacing.regular)) }
}
