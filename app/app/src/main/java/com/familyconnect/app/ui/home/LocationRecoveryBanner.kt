package com.familyconnect.app.ui.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.LocateOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WifiOff
import com.familyconnect.app.core.location.LocationRecovery
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.theme.AppShapes

/** Explains why location stopped or degraded and deep-links to the setting that fixes it (#50). */
@Composable
internal fun LocationRecoveryBanner(recovery: LocationRecovery, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val toast = LocalAppToastState.current
    val content = recovery.content()
    Surface(
        modifier = modifier.widthIn(max = 320.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = AppShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.95f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(content.icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(content.message, style = MaterialTheme.typography.labelMedium)
                val intent = content.settingsAction?.let { action ->
                    Intent(action).apply {
                        if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) data = Uri.parse("package:${context.packageName}")
                    }
                }
                if (intent != null && content.actionLabel != null) {
                    AppButton(
                        text = content.actionLabel,
                        style = AppButtonStyle.Text,
                        size = AppButtonSize.Small,
                        onClick = {
                            try {
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                toast.show("Open your phone's Settings to fix this.", type = AppToastType.Warning)
                            }
                        },
                    )
                }
            }
        }
    }
}

private data class BannerContent(
    val message: String,
    val icon: ImageVector,
    val settingsAction: String? = null,
    val actionLabel: String? = null,
)

private fun LocationRecovery.content(): BannerContent = when (this) {
    LocationRecovery.PERMISSION_REVOKED -> BannerContent(
        "Location access was turned off, so your location is no longer collected. Chat and Moments still work.",
        Lucide.LocateOff, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "Allow location",
    )
    LocationRecovery.APPROXIMATE_ONLY -> BannerContent(
        "Only approximate location is allowed. Your position may be off by a few kilometres.",
        Lucide.LocateOff, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "Allow precise",
    )
    LocationRecovery.LOCATION_OFF -> BannerContent(
        "Your phone's Location is off, so no new position can be found.",
        Lucide.LocateOff, Settings.ACTION_LOCATION_SOURCE_SETTINGS, "Turn on Location",
    )
    LocationRecovery.AIRPLANE_MODE -> BannerContent(
        "Airplane mode is on. Family locations won't refresh until you're back online.",
        Lucide.WifiOff, Settings.ACTION_AIRPLANE_MODE_SETTINGS, "Airplane mode settings",
    )
    LocationRecovery.OFFLINE -> BannerContent(
        "You're offline. Family locations won't refresh until you reconnect.",
        Lucide.WifiOff,
    )
}
