package com.familyconnect.app.ui.moments.capture

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.capture.components.CaptureLocationSection
import com.familyconnect.app.ui.moments.capture.components.CapturePreview
import com.familyconnect.app.ui.moments.capture.components.rememberPlaceName

@Composable
internal fun CaptureScreen(vm: CaptureViewModel, onBack: () -> Unit, onPost: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val placeName by rememberPlaceName((state.place as? PlaceState.Attached)?.fix)

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), vm::onPhotoResult)
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val approximate = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (precise || approximate) vm.enableLocation(precise) else vm.onLocationDenied()
    }

    fun takePhoto() {
        vm.dismissMessage()
        val uri = vm.preparePhoto() ?: return
        try {
            camera.launch(Uri.parse(uri))
        } catch (_: ActivityNotFoundException) {
            vm.onCameraUnavailable()
        }
    }

    fun toggleLocation(on: Boolean) {
        if (!on) return vm.disableLocation()
        when {
            context.granted(Manifest.permission.ACCESS_FINE_LOCATION) -> vm.enableLocation(precise = true)
            context.granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> vm.enableLocation(precise = false)
            else -> locationPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        AppHeader(title = "New moment", onBack = onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = AppSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
        ) {
            CaptureLocationSection(state.place, placeName, onToggle = ::toggleLocation, onRetry = vm::retryLocation)
            CapturePreview(photo = state.photo, onTakePhoto = ::takePhoto)
            AppTextField(
                value = state.caption,
                onValueChange = vm::updateCaption,
                placeholder = "Write a caption…",
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minLines = 2,
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            state.message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        CaptureControls(
            hasPhoto = state.photo != null,
            onTakePhoto = ::takePhoto,
            onDiscard = vm::discardPhoto,
            onPost = onPost,
        )
    }
}

@Composable
private fun CaptureControls(hasPhoto: Boolean, onTakePhoto: () -> Unit, onDiscard: () -> Unit, onPost: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (hasPhoto) {
                AppIconButton(onClick = onDiscard) { Icon(Lucide.X, contentDescription = "Discard photo") }
            }
        }
        ShutterButton(label = if (hasPhoto) "Retake photo" else "Take photo", onClick = onTakePhoto)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            AppButton(text = "Post", onClick = onPost, enabled = hasPhoto, size = AppButtonSize.Small)
        }
    }
}

@Composable
private fun ShutterButton(label: String, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, label = "shutter-scale")
    Box(
        Modifier.size(72.dp).scale(scale)
            .border(3.dp, color, CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(6.dp)
            .background(color, CircleShape),
    )
}

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
