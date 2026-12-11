package com.familyconnect.app.ui.family.invite

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.time.Instant
import kotlinx.coroutines.delay

@Composable
internal fun FamilyInviteScreen(vm: InviteViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val current = state
    val ready = current.ready
    val expired by produceState(
        initialValue = ready != null && !Instant.now().isBefore(ready.expiresAt),
        key1 = ready,
    ) {
        value = ready != null && !Instant.now().isBefore(ready.expiresAt)
        while (ready != null && !value) {
            delay(1_000)
            value = !Instant.now().isBefore(ready.expiresAt)
        }
    }
    AppScreenLayout("Invite to Family", onBack) {
        if (current == InviteState.Unavailable) {
            item { Text("Only the current Family Owner can create an invite.") }
        }
        if (current is InviteState.Error) item { Text(current.message) }
        if (ready != null) {
            if (expired) {
                item { Text("This code has expired.") }
            } else {
                item { InviteQr(ready.invite.token) }
                item {
                    SelectionContainer { Text(ready.invite.token.chunked(4).joinToString("-")) }
                }
                item {
                    AppButton(
                        text = "Share invite",
                        onClick = {
                            val chunked = ready.invite.token.chunked(4).joinToString("-")
                            val text = "Join my family on Family Connect: " +
                                "https://${BuildConfig.APP_LINK_HOST}/join#${ready.invite.token}\n" +
                                "Invite code: $chunked"
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share invite"))
                        },
                        style = AppButtonStyle.Secondary,
                    )
                }
                item { Text("Ask the recipient to scan this in FamilyConnect or enter the code by hand.") }
                item { Text("Getting a new code leaves this one usable until it expires or is used.") }
            }
        }
        if (current != InviteState.Unavailable) {
            item {
                AppButton(
                    text = if (ready != null) "New code" else "Create code",
                    onClick = vm::create,
                    isLoading = current is InviteState.Creating,
                )
            }
        }
    }
}

@Composable
private fun InviteQr(token: String) {
    val image = remember(token) {
        val bits = QRCodeWriter().encode(token, BarcodeFormat.QR_CODE, 256, 256)
        val pixels = IntArray(bits.width * bits.height) { i ->
            if (bits[i % bits.width, i / bits.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        Bitmap.createBitmap(pixels, bits.width, bits.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Image(
        bitmap = image,
        contentDescription = "Family invite QR code",
        modifier = Modifier.size(240.dp),
        filterQuality = FilterQuality.None,
    )
}
