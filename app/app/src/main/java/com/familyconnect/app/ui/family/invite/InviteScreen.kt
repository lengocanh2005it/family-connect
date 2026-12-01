package com.familyconnect.app.ui.family.invite

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

@Composable
internal fun InviteScreen(vm: InviteViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    AppScreenLayout("Invite to your family", onBack) {
        when (val current = state) {
            is InviteUiState.Ready -> {
                item {
                    Text("Scan to join ${current.familyName}", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "On the other phone, open Join a family and scan this code, or type the code below.",
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item { QrCode(current.qrPayload) }
                item {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(current.displayCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                        Text(
                            "Expires in ${formatCountdown(current.secondsLeft)} · works once",
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item { AppButton("New code", onClick = vm::generate, Modifier.fillMaxWidth(), style = AppButtonStyle.Outlined) }
            }
            InviteUiState.Loading -> item { AppButton("Creating code", onClick = {}, Modifier.fillMaxWidth(), isLoading = true) }
            else -> {
                item { Text(current.message(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
                if (current != InviteUiState.NotOwner) {
                    item { AppButton("New code", onClick = vm::generate, Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

@Composable
private fun QrCode(payload: String) {
    val matrix = remember(payload) { qrMatrix(payload) }
    // QR codes need dark modules on a light background in every theme.
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White, RoundedCornerShape(16.dp)).padding(24.dp)
            .semantics { contentDescription = "Invite QR code" },
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val cell = size.width / matrix.width
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell, cell))
            }
        }
    }
}

/** Module grid without ZXing's quiet zone; the white padding around the canvas provides it. */
internal fun qrMatrix(payload: String): BitMatrix = QRCodeWriter().encode(
    payload,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
)

internal fun formatCountdown(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

private fun InviteUiState.message(): String = when (this) {
    InviteUiState.NotOwner -> "Only a family owner can invite people. Create a family first, or ask your family owner for a code."
    InviteUiState.Expired -> "The code expired. Tap New code when the other phone is ready."
    InviteUiState.ClockWrong -> "The code expired as soon as it arrived. Check your phone's date and time, then try again."
    is InviteUiState.Failed -> when (error) {
        ApiError.Network -> "Cannot reach the server. Check your connection and try again."
        ApiError.Unauthorized -> "Your session has ended. Please sign in again."
        ApiError.AppUpdateRequired -> "Please update the app to continue."
        is ApiError.RateLimited -> error.friendlyMessage()
        else -> "Unable to create an invite code. Please try again."
    }
    else -> ""
}
