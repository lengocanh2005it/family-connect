package com.familyconnect.app.ui.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyconnect.app.dto.CheckinType
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.displayTime
import com.familyconnect.app.ui.moments.feed.feedMessage

@Composable
internal fun CheckinTimelineScreen(vm: CheckinTimelineViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    AppScreenLayout("Check-ins", onBack) {
        when (val current = state) {
            TimelineUiState.Loading -> item { CircularProgressIndicator() }
            TimelineUiState.NoFamily -> item { Text("Join or create a family to see check-ins.") }
            is TimelineUiState.Failed -> item {
                Text(current.error.feedMessage())
                AppButton("Try again", vm::load)
            }
            is TimelineUiState.Ready -> {
                if (current.items.isEmpty()) item { Text("No check-ins yet.") }
                items(current.items, key = { it.id }) { checkin ->
                    val who = if (checkin.userId == current.context.myUserId) "You" else current.context.names[checkin.userId] ?: "Former member"
                    val action = if (checkin.type == CheckinType.OUT) "checked out of" else "checked in at"
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                        Text("$who $action ${checkin.placeName}", fontWeight = FontWeight.Bold)
                        Text(displayTime(checkin.createdAt), style = MaterialTheme.typography.labelSmall)
                        CheckinLabels(checkin)
                    }
                }
                if (current.nextCursor != null) item {
                    if (!current.moreFailed) LaunchedEffect(current.nextCursor) { vm.loadMore() }
                    AppButton(if (current.moreFailed) "Could not load. Try again" else "Load older check-ins", vm::loadMore, style = AppButtonStyle.Text, isLoading = current.loadingMore)
                }
            }
        }
    }
}
