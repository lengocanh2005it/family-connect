package com.familyconnect.app.ui.home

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
import androidx.compose.ui.res.stringResource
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
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppConfirmationDialog
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.UiText

@Composable
internal fun LocationPermissionButton(vm: HomeViewModel, modifier: Modifier = Modifier) {
    val isLocationEnabled by vm.isLocationEnabled.collectAsStateWithLifecycle()
    val isLocating = vm.locationStatus.collectAsStateWithLifecycle().value == UiText(R.string.location_getting)
    val context = LocalContext.current
    val preciseLabel = stringResource(R.string.location_precise)
    val approximateLabel = stringResource(R.string.location_approximate)
    val getLocationLabel = stringResource(R.string.location_get)
    val buttonDescription = stringResource(if (isLocationEnabled) R.string.location_turn_off else R.string.location_turn_on)
    val settingsFallbackToast = stringResource(R.string.location_settings_permission_unavailable)
    val activity = remember(context) { context.findActivity() }
    val preferences = remember(context) {
        context.getSharedPreferences("location-permission", Context.MODE_PRIVATE)
    }
    val toast = LocalAppToastState.current
    var showDisclosure by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTurnOff by rememberSaveable { mutableStateOf(false) }
    var requestPending by rememberSaveable { mutableStateOf(false) }
    var accuracy by remember { mutableStateOf<String?>(null) }

    fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun refreshPermission() {
        val precise = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val approximate = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        accuracy = when {
            precise -> preciseLabel
            approximate -> approximateLabel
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

    LaunchedEffect(Unit) {
        val precise = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val approximate = precise || hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (approximate && !vm.isLocationEnabled.value && !preferences.getBoolean(TURNED_OFF_KEY, false)) {
            vm.getCurrentLocation(precise)
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        requestPending = false
        refreshPermission()
        val precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val approximate = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (precise || approximate) {
            preferences.edit().remove(TURNED_OFF_KEY).apply()
            vm.getCurrentLocation(precise)
        } else {
            val blocked = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
            preferences.edit().putBoolean("blocked", blocked).apply()
            showSettings = blocked
            vm.setLocationStatus(UiText(R.string.location_off_optional))
        }
    }

    AppButton(
        text = if (isLocationEnabled) accuracy ?: getLocationLabel else getLocationLabel,
        modifier = modifier.semantics {
            selected = isLocationEnabled
            contentDescription = buttonDescription
        },
        style = AppButtonStyle.Elevated,
        size = AppButtonSize.Medium,
        leadingIcon = {
            if (isLocating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(if (isLocationEnabled) Lucide.LocateFixed else Lucide.Locate, contentDescription = null, modifier = Modifier.size(20.dp))
        },
        enabled = !requestPending,
        onClick = {
            if (vm.isLocationEnabled.value) {
                showTurnOff = true
                return@AppButton
            }
            refreshPermission()
            if (hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION) || hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                preferences.edit().remove(TURNED_OFF_KEY).apply()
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

    if (showTurnOff) {
        AppConfirmationDialog(
            title = stringResource(R.string.location_turn_off_title),
            text = stringResource(R.string.location_turn_off_explanation),
            confirmText = stringResource(R.string.location_turn_off),
            destructive = true,
            onConfirm = {
                showTurnOff = false
                preferences.edit().putBoolean(TURNED_OFF_KEY, true).apply()
                vm.turnOffLocation()
            },
            onDismissRequest = { showTurnOff = false },
        )
    }
    if (showDisclosure) {
        AppConfirmationDialog(
            title = stringResource(R.string.location_use_title),
            text = stringResource(R.string.location_use_explanation),
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.action_not_now),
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
            title = stringResource(R.string.location_access_off_title),
            text = stringResource(R.string.location_settings_explanation),
            confirmText = stringResource(R.string.location_open_settings),
            dismissText = stringResource(R.string.action_not_now),
            illustration = painterResource(R.drawable.img_location),
            onConfirm = {
                showSettings = false
                try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                } catch (_: ActivityNotFoundException) {
                    toast.show(settingsFallbackToast, type = AppToastType.Warning)
                }
            },
            onDismissRequest = { showSettings = false },
        )
    }
}

private const val TURNED_OFF_KEY = "turned_off"

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
