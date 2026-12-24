package com.familyconnect.app.ui.family.invite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ScanLine
import com.composables.icons.lucide.Users
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.home.share.ShareCard
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun JoinFamilyScreen(
    vm: JoinFamilyViewModel,
    onBack: () -> Unit,
    onJoined: (String) -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val state by vm.state.collectAsStateWithLifecycle()
    val token by vm.token.collectAsStateWithLifecycle()
    var scanning by remember { mutableStateOf(false) }
    val joined = state as? JoinFamilyState.Joined
    LaunchedEffect(joined) { joined?.let { onJoined(it.familyId) } }
    LaunchedEffect(state) {
        if ((state as? JoinFamilyState.Error)?.returnToFamily == true) onBack()
    }

    val ready = state.previewReady
    val busy = state is JoinFamilyState.Previewing || state is JoinFamilyState.Joining
    val canEdit = !busy && !scanning && joined == null
    AppScreenLayout(stringResource(R.string.join_family_title), onBack) {
        item {
            Text(
                stringResource(R.string.join_family_instructions),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppButton(
                text = stringResource(R.string.join_family_scan_qr),
                onClick = {
                    scanning = true
                    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                    GmsBarcodeScanning.getClient(context, options).startScan().addOnCompleteListener { task ->
                        when {
                            task.isSuccessful -> vm.scanned(task.result.rawValue)
                            !task.isCanceled -> vm.scannerUnavailable()
                        }
                        scanning = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = canEdit,
                style = AppButtonStyle.Secondary,
                size = AppButtonSize.Large,
                leadingIcon = { Icon(Lucide.ScanLine, contentDescription = null, Modifier.size(20.dp)) },
            )
        }
        item {
            AppTextField(
                value = token,
                onValueChange = vm::updateToken,
                placeholder = CODE_FORMAT,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.join_family_code_placeholder),
                error = (state as? JoinFamilyState.Error)?.message?.resolve(),
                enabled = canEdit,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
        }
        if (ready != null) {
            item {
                ShareCard {
                    Row(
                        Modifier.fillMaxWidth().padding(AppSpacing.regular),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
                    ) {
                        AppIconBadge(Lucide.Users, size = 48.dp, highlighted = true)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                stringResource(R.string.join_family_preview_family, ready.familyName),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(stringResource(R.string.join_family_preview_inviter, ready.inviterName), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                stringResource(R.string.join_family_expiration, formatInviteExpiry(ready.expiresAt, locale)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item {
            AppButton(
                text = stringResource(if (ready != null) R.string.join_family_join else R.string.join_family_check_code),
                onClick = { if (ready != null) vm.join() else vm.preview() },
                modifier = Modifier.fillMaxWidth(),
                size = AppButtonSize.Large,
                enabled = canEdit && (ready != null || token.isNotBlank()),
                isLoading = busy,
            )
        }
    }
}

private const val CODE_FORMAT = "XXXX-XXXX-XXXX-XXXX"

private fun formatInviteExpiry(expiresAt: Instant, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(expiresAt)
