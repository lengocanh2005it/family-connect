package com.familyconnect.app.ui.moments.capture

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.R
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.components.AppTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
import com.familyconnect.app.ui.moments.capture.components.CaptureLocationSection
import com.familyconnect.app.ui.moments.capture.components.CapturePhotoStrip
import com.familyconnect.app.ui.moments.capture.components.CapturePreview
import com.familyconnect.app.ui.moments.capture.components.PhotoCropDialog
import com.familyconnect.app.ui.moments.capture.components.PhotoEditActions
import com.familyconnect.app.ui.moments.capture.components.rememberPlaceName

@Composable
internal fun CaptureScreen(vm: CaptureViewModel, onBack: () -> Unit, onPosted: () -> Unit, onQueued: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val placeName by rememberPlaceName((state.place as? PlaceState.Attached)?.fix)
    val posted = state.post == PostState.Posted || state.post == PostState.Queued
    var cropping by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.post) {
        when (state.post) {
            PostState.Posted -> onPosted()
            PostState.Queued -> onQueued()
            else -> Unit
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), vm::onPhotoResult)
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val precise = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val approximate = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (precise || approximate) vm.enableLocation(precise) else vm.onLocationDenied()
    }

    fun takePhoto(retake: Boolean = false) {
        vm.dismissMessage()
        val uri = vm.preparePhoto(retake) ?: return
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

    fun leave() {
        vm.discardDraft()
        onBack()
    }
    BackHandler(onBack = ::leave)

    Column(Modifier.fillMaxSize().appBackground().safeDrawingPadding()) {
        AppHeader(title = stringResource(R.string.moments_new), onBack = ::leave)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.medium).padding(top = AppSpacing.small, bottom = AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
        ) {
            CaptureLocationSection(
                place = state.place,
                detectedName = placeName,
                customName = state.customPlaceName,
                onToggle = ::toggleLocation,
                onRetry = vm::retryLocation,
                onRename = vm::renamePlace,
                renameEnabled = state.canEdit,
            )
            CapturePreview(
                photo = state.photo,
                onTakePhoto = { takePhoto() },
                edits = PhotoEditActions(
                    onCrop = { cropping = true },
                    onRotate = vm::rotatePhoto,
                    onRetake = { takePhoto(retake = true) },
                    onDelete = vm::discardPhoto,
                ).takeIf { state.canEdit },
            )
            if (state.photos.isNotEmpty()) {
                CapturePhotoStrip(
                    photos = state.photos,
                    selected = state.selected,
                    canAdd = state.canAddPhoto && !posted,
                    onSelect = vm::selectPhoto,
                    onAdd = { takePhoto() },
                )
            }
            AppTextField(
                value = state.caption,
                onValueChange = vm::updateCaption,
                placeholder = stringResource(R.string.moments_caption_placeholder),
                modifier = Modifier.fillMaxWidth(),
                enabled = state.canEdit,
                singleLine = false,
                minLines = 2,
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            state.message?.let {
                Text(it.resolve(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            PostStatus(state.post)
        }
        CaptureControls(
            photoCount = state.photos.size,
            posting = state.isPosting || posted,
            canConfirm = state.hasUnconfirmedPost,
            onTakePhoto = { takePhoto() },
            onPost = { vm.post(placeName) },
        )
    }

    val cropTarget = state.photo
    if (cropping && cropTarget != null && !state.isPosting) {
        PhotoCropDialog(
            photo = cropTarget,
            onDone = { crop ->
                vm.cropPhoto(crop)
                cropping = false
            },
            onDismiss = { cropping = false },
        )
    }
}

@Composable
private fun PostStatus(post: PostState) {
    when (post) {
        is PostState.Uploading -> Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(stringResource(R.string.moments_uploading_photo, (post.progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { post.progress }, modifier = Modifier.fillMaxWidth())
        }
        PostState.Creating -> Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            Text(stringResource(R.string.moments_posting), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        is PostState.Failed ->
            Text(post.message.resolve(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        PostState.Queued -> Text(
            stringResource(R.string.moments_queued_offline),
            style = MaterialTheme.typography.bodySmall,
        )
        PostState.Idle, PostState.Posted -> Unit
    }
}

@Composable
private fun CaptureControls(
    photoCount: Int,
    posting: Boolean,
    canConfirm: Boolean,
    onTakePhoto: () -> Unit,
    onPost: () -> Unit,
) {
    val hasPhoto = photoCount > 0
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f))
        ShutterButton(label = stringResource(if (hasPhoto) R.string.moments_add_photo else R.string.moments_take_photo), onClick = onTakePhoto)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            AppButton(text = stringResource(R.string.moments_post), onClick = onPost, enabled = hasPhoto || canConfirm, isLoading = posting, size = AppButtonSize.Medium)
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
