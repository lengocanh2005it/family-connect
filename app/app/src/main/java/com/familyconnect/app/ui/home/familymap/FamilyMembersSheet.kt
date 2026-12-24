package com.familyconnect.app.ui.home.familymap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.familyconnect.app.R
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FamilyMembersSheet(
    state: FamilyMapUiState,
    selectedUserId: String?,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }

    fun closeThenSelect(userId: String) {
        if (isClosing) return
        isClosing = true
        scope.launch {
            try {
                sheetState.hide()
                if (!sheetState.isVisible) {
                    onDismiss()
                    onSelect(userId)
                }
            } finally {
                isClosing = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetShape,
        containerColor = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.regular),
        ) {
            SheetHeader(state)
            AppButton(stringResource(R.string.manage_families), onManage, Modifier.fillMaxWidth().padding(bottom = AppSpacing.regular), style = AppButtonStyle.Outlined)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = AppShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                when (state) {
                    FamilyMapUiState.Loading ->
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(AppSpacing.large),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainer,
                        )
                    FamilyMapUiState.Error -> LoadError(onRetry)
                    is FamilyMapUiState.Content ->
                        if (state.members.isEmpty()) EmptyFamily()
                        else FamilyMemberList(state.members, selectedUserId, onSelect = { closeThenSelect(it) })
                }
            }
        }
    }
}

private val SheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

@Composable
private fun SheetHandle() {
    Box(
        Modifier
            .padding(top = AppSpacing.medium, bottom = AppSpacing.small)
            .size(width = 36.dp, height = 4.dp)
            .background(MaterialTheme.colorScheme.outlineVariant, AppShapes.pill),
    )
}

@Composable
private fun SheetHeader(state: FamilyMapUiState) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.tiny, end = AppSpacing.tiny, top = AppSpacing.small, bottom = AppSpacing.medium),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.family),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.tap_someone_to_find_them),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val members = (state as? FamilyMapUiState.Content)?.members
        if (!members.isNullOrEmpty()) {
            Text(
                text = pluralStringResource(R.plurals.members_sharing, state.sharingCount(), state.sharingCount(), members.size),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainer, AppShapes.pill)
                    .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.tiny + 2.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun FamilyMapUiState.sharingCount(): Int =
    (this as? FamilyMapUiState.Content)?.members?.count {
        it.freshness == Freshness.FRESH || it.freshness == Freshness.STALE || it.freshness == Freshness.UNKNOWN
    } ?: 0
