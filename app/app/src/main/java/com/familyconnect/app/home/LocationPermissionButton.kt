package com.familyconnect.app.home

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
import androidx.compose.ui.res.painterResource
import com.familyconnect.app.R
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Locate
import com.composables.icons.lucide.LocateFixed
import com.composables.icons.lucide.Lucide
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppConfirmationDialog
import com.familyconnect.app.common.components.LocalAppToastState
import com.familyconnect.app.model.AppButtonSize
import com.familyconnect.app.model.AppButtonStyle
import com.familyconnect.app.model.AppToastType

@Composable
internal fun LocationPermissionButton(vm: HomeViewModel, modifier: Modifier = Modifier) {
    val isLocationEnabled by vm.isLocationEnabled.collectAsStateWithLifecycle()
    val isLocating = vm.locationStatus.collectAsStateWithLifecycle().value == "Getting location…"
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val preferences = remember(context) {
        context.getSharedPreferences("location-permission", Context.MODE_PRIVATE)
    }
    val toast = LocalAppToastState.current
    var showDisclosure by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var requestPending by rememberSaveable { mutableStateOf(false) }
    var accuracy by remember { mutableStateOf<String?>(null) }

    fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun refreshPermission() {
        val precise = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val approximate = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        accuracy = when {
            precise -> "Precise location"
            approximate -> "Approximate location"
            else -> null
        }
        vm.updateLocationPermission(precise, approximate)
        if (precise || approximate) {
            preferences.edit().remove("blocked").apply()
            showDisclosure = false
            showSettings = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshPermission() }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        requestPending = false
        refreshPermission()
        val precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val approximate = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (precise || approximate) {
            vm.getCurrentLocation(precise)
        } else {
            // Rationale is also false before the first request; only record blocking after a result.
            val blocked = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
            preferences.edit().putBoolean("blocked", blocked).apply()
            showSettings = blocked
            vm.setLocationStatus("Location is off. Chat and Moments are still available.")
        }
    }

    AppButton(
        text = if (isLocationEnabled) accuracy ?: "Get location" else "Get location",
        modifier = modifier.semantics {
            selected = isLocationEnabled
            contentDescription = if (isLocationEnabled) "Turn off location" else "Turn on location"
        },
        style = AppButtonStyle.Text,
        size = AppButtonSize.Medium,
        leadingIcon = {
            if (isLocating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(if (isLocationEnabled) Lucide.LocateFixed else Lucide.Locate, contentDescription = null, modifier = Modifier.size(20.dp))
        },
        enabled = !requestPending,
        onClick = {
            if (vm.isLocationEnabled.value) {
                vm.turnOffLocation()
                return@AppButton
            }
            refreshPermission()
            if (hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION) || hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                vm.getCurrentLocation(hasPermission(Manifest.permission.ACCESS_FINE_LOCATION))
            } else {
                val canAskAgain = activity != null &&
                    (ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ||
                        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION))
                if (preferences.getBoolean("blocked", false) && !canAskAgain) showSettings = true
                else showDisclosure = true
            }
        },
    )

    if (showDisclosure) {
        AppConfirmationDialog(
            title = "Use your location?",
            text = "FamilyConnect uses your location to show where you are on the map when you ask. " +
                "Precise and approximate location both work. Granting access does not start sharing. " +
                "You can skip this and still use Chat and Moments. Background location is not requested.",
            confirmText = "Continue",
            dismissText = "Not now",
            illustration = painterResource(R.drawable.img_location),
            onConfirm = {
                showDisclosure = false
                requestPending = true
                launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            },
            onDismissRequest = { showDisclosure = false },
        )
    }
    if (showSettings) {
        AppConfirmationDialog(
            title = "Location access is off",
            text = "To use your location, enable Location in the app's system settings. " +
                "Chat and Moments are still available without it.",
            confirmText = "Open Settings",
            dismissText = "Not now",
            illustration = painterResource(R.drawable.img_location),
            onConfirm = {
                // Consume the action before leaving; returning from Settings must never reopen it.
                showSettings = false
                try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                } catch (_: ActivityNotFoundException) {
                    toast.show("Open the app's Location permission in system settings.", type = AppToastType.Warning)
                }
            },
            onDismissRequest = { showSettings = false },
        )
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
