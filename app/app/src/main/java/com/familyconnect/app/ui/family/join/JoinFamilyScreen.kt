package com.familyconnect.app.ui.family.join

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

@Composable
internal fun JoinFamilyScreen(vm: JoinFamilyViewModel, onBack: () -> Unit, onJoined: (ClaimedFamily) -> Unit) {
    val code by vm.code.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(state) {
        when (val current = state) {
            is JoinFamilyUiState.Joined -> onJoined(current.family)
            is JoinFamilyUiState.Failed -> {
                toast.show(current.error.joinMessage(), type = AppToastType.Error)
                vm.errorShown()
            }
            JoinFamilyUiState.NotAnInviteQr -> {
                toast.show("This QR code is not a FamilyConnect invite.", type = AppToastType.Error)
                vm.errorShown()
            }
            else -> Unit
        }
    }

    val context = LocalContext.current
    fun scan() {
        // Google code scanner: Play services owns the camera UI, so the app needs no camera permission.
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { barcode -> vm.onScanned(barcode.rawValue) }
            .addOnFailureListener {
                toast.show("The QR scanner is not available. Type the code instead.", type = AppToastType.Error)
            }
    }

    AppScreenLayout("Join a family", onBack) {
        item {
            AppButton(
                text = "Scan QR code",
                onClick = ::scan,
                modifier = Modifier.fillMaxWidth(),
                enabled = state != JoinFamilyUiState.Submitting,
            )
        }
        item {
            Text("Or enter the invite code", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Ask the family owner for the 16-character code under their QR.",
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppTextField(
                value = code,
                onValueChange = vm::updateCode,
                placeholder = "XXXX-XXXX-XXXX-XXXX",
                modifier = Modifier.fillMaxWidth(),
                enabled = state != JoinFamilyUiState.Submitting,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { vm.join() }),
            )
        }
        item {
            AppButton(
                text = "Join family",
                onClick = vm::join,
                style = AppButtonStyle.Outlined,
                modifier = Modifier.fillMaxWidth(),
                enabled = canonicalInviteCode(code) != null,
                isLoading = state == JoinFamilyUiState.Submitting,
            )
        }
    }
}

internal fun ApiError.joinMessage(): String = when (this) {
    ApiError.InviteUnavailable -> "This code is invalid or has expired. Ask the family owner for a new one."
    is ApiError.Validation -> "Check the code. It has 16 letters and numbers."
    ApiError.Network -> "Cannot reach the server. Check your connection and try again."
    ApiError.AppUpdateRequired -> "Please update the app to continue."
    ApiError.Unauthorized -> "Your session has ended. Please sign in again."
    is ApiError.RateLimited -> friendlyMessage()
    else -> "Unable to join the family. Please try again."
}
