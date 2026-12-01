package com.familyconnect.app.ui.chat.thread

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The composer's "Share my location" action (F18, W3-T5): asks for foreground location only when
 * needed, takes one fix, previews it, and calls [onSend] with the snapshot once confirmed.
 */
@Composable
internal fun ShareLocationAction(vm: LocationSnapshotViewModel, onSend: (ChatLocation) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toast = LocalAppToastState.current
    var explain by rememberSaveable { mutableStateOf(false) }
    val activity = remember(context) { context.findActivity() }

    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (precise || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            vm.locate(precise)
        } else {
            // Android stops showing the prompt after repeated denials: only Settings can grant it then.
            val canAskAgain = activity != null &&
                (ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ||
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION))
            vm.permissionDenied(permanently = !canAskAgain)
        }
    }

    AppIconButton(
        onClick = {
            when {
                granted(Manifest.permission.ACCESS_FINE_LOCATION) -> vm.locate(precise = true)
                granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> vm.locate(precise = false)
                else -> explain = true
            }
        },
        enabled = state != SnapshotUiState.Locating,
    ) {
        if (state == SnapshotUiState.Locating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Lucide.MapPin, "Share my location")
    }

    if (explain) AppConfirmationDialog(
        title = "Share your location?",
        text = "FamilyConnect takes your position once and shows it to you before sending. " +
            "It is a fixed snapshot: it never updates or tracks you. Only foreground location is used.",
        confirmText = "Continue",
        dismissText = "Not now",
        onConfirm = { launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) },
        onDismissRequest = { explain = false },
    )

    when (val current = state) {
        is SnapshotUiState.Preview -> AppConfirmationDialog(
            title = "Send your location?",
            text = previewText(current),
            confirmText = "Send",
            onConfirm = { vm.confirm()?.let(onSend) },
            // Confirm also closes the dialog; keep a "too old" message it may have set.
            onDismissRequest = { if (vm.state.value is SnapshotUiState.Preview) vm.dismiss() },
        )
        is SnapshotUiState.PermissionDenied -> AppConfirmationDialog(
            title = "Location access is off",
            text = "To share where you are, allow Location for FamilyConnect" +
                (if (current.permanently) " in the app's system settings." else ".") +
                " You can still send messages and photos without it.",
            confirmText = if (current.permanently) "Open Settings" else "OK",
            dismissText = "Not now",
            onConfirm = {
                if (current.permanently) try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                } catch (_: ActivityNotFoundException) {
                    toast.show("Open the app's Location permission in system settings.", type = AppToastType.Warning)
                }
            },
            onDismissRequest = vm::dismiss,
        )
        is SnapshotUiState.Failed -> AppConfirmationDialog(
            title = "Location not available",
            text = current.message,
            confirmText = "Try again",
            dismissText = "Close",
            onConfirm = { vm.dismiss(); vm.locate(granted(Manifest.permission.ACCESS_FINE_LOCATION)) },
            onDismissRequest = { if (vm.state.value is SnapshotUiState.Failed) vm.dismiss() },
        )
        SnapshotUiState.Idle, SnapshotUiState.Locating -> Unit
    }
}

private fun previewText(preview: SnapshotUiState.Preview): String {
    val location = preview.location
    val time = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).format(location.capturedAt.atZone(ZoneId.systemDefault()))
    val kind = if (preview.precise) "Precise" else "Approximate"
    return "%.5f, %.5f\n%s, within about %d m, taken at %s.\nYour family sees this point only. It does not update."
        .format(Locale.ROOT, location.lat, location.lon, kind, location.accuracyMeters.toLong(), time)
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
