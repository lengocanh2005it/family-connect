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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve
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
    val shareChooserTitle = stringResource(R.string.family_invite_share_chooser)
    val shareText = ready?.let {
        stringResource(
            R.string.family_invite_share_text,
            BuildConfig.APP_LINK_HOST,
            it.invite.token,
            it.invite.token.chunked(4).joinToString("-"),
        )
    }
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
    AppScreenLayout(stringResource(R.string.family_invite_title), onBack) {
        if (current == InviteState.Unavailable) {
            item { Text(stringResource(R.string.family_invite_owner_only)) }
        }
        if (current is InviteState.Error) item { Text(current.message.resolve()) }
        if (ready != null) {
            if (expired) {
                item { Text(stringResource(R.string.family_invite_expired)) }
            } else {
                item { InviteQr(ready.invite.token) }
                item {
                    SelectionContainer { Text(ready.invite.token.chunked(4).joinToString("-")) }
                }
                item {
                    AppButton(
                        text = stringResource(R.string.family_invite_share_button),
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText.orEmpty())
                            }
                            context.startActivity(Intent.createChooser(intent, shareChooserTitle))
                        },
                        style = AppButtonStyle.Secondary,
                    )
                }
                item { Text(stringResource(R.string.family_invite_guidance)) }
                item { Text(stringResource(R.string.family_invite_replacement_note)) }
            }
        }
        if (current != InviteState.Unavailable) {
            item {
                AppButton(
                    text = stringResource(if (ready != null) R.string.family_invite_new_code else R.string.family_invite_create_code),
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
        contentDescription = stringResource(R.string.family_invite_qr_description),
        modifier = Modifier.size(240.dp),
        filterQuality = FilterQuality.None,
    )
}
