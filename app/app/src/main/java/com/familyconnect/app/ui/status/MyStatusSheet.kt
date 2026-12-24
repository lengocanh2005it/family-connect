package com.familyconnect.app.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPinOff
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

private val StatusSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MyStatusSheet(
    state: MyStatusUiState,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onSave: (text: String, emoji: String, expiry: StatusExpiry) -> Unit,
    onClear: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = StatusSheetShape,
        containerColor = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = AppSpacing.medium, bottom = AppSpacing.small)
                    .size(width = 36.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant, AppShapes.pill),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.regular),
        ) {
            Column(
                modifier = Modifier.padding(
                    start = AppSpacing.tiny,
                    end = AppSpacing.tiny,
                    top = AppSpacing.small,
                    bottom = AppSpacing.medium,
                ),
            ) {
                Text(
                    stringResource(R.string.status_sheet_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (state != MyStatusUiState.NoFamily) {
                    MetaLabel(Lucide.MapPinOff, stringResource(R.string.status_privacy_note))
                }
            }
            if (state == MyStatusUiState.NoFamily) {
                Text(
                    stringResource(R.string.status_no_family),
                    modifier = Modifier.padding(horizontal = AppSpacing.tiny),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MyStatusPanel(
                state = state,
                onEdit = onEdit,
                onCancel = onCancel,
                onSave = onSave,
                onClear = onClear,
                onRetry = onRetry,
            )
        }
    }
}
