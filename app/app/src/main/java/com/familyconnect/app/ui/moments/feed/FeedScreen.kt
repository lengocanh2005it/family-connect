package com.familyconnect.app.ui.moments.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.ui.chat.thread.PhotoLoad
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.offline.OfflineBanner
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.MomentPhoto
import com.familyconnect.app.ui.moments.ReactionBar
import com.familyconnect.app.ui.moments.displayTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedScreen(vm: FeedViewModel, onBack: () -> Unit, onCreate: () -> Unit, onOpen: (momentId: String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val toast = LocalAppToastState.current
    LaunchedEffect(vm) { vm.notices.collect { toast.show(it) } }
    // Back from Create or a deleted moment: show the newest page again.
    LifecycleResumeEffect(vm) {
        if (vm.state.value is FeedUiState.Ready) vm.refresh()
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        AppHeader("Moments", onBack, actions = { AppIconButton(onClick = onCreate) { Icon(Lucide.Camera, "Post a moment") } })
        OfflineBanner((state as? FeedUiState.Ready)?.savedAt)
        when (val current = state) {
            FeedUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            FeedUiState.NoFamily -> Message("Join or create a family to share moments.")
            is FeedUiState.Failed -> Message(current.error.feedMessage()) { AppButton("Try again", vm::load) }
            is FeedUiState.Ready -> PullToRefreshBox(current.refreshing, vm::refresh, Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(AppSpacing.regular),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.regular),
                ) {
                    if (current.moments.isEmpty()) item {
                        Text("No moments yet. Post the first photo for your family.", Modifier.padding(AppSpacing.large))
                    }
                    items(current.moments, key = { it.id }) { moment ->
                        MomentCard(moment, current.context.names[moment.authorId] ?: "Former member", photos, vm::loadPhoto, { vm.react(moment.id, it) }) { onOpen(moment.id) }
                    }
                    if (current.nextCursor != null) item {
                        // Reaching the end asks for the next page; the button is the retry after a failure.
                        if (!current.moreFailed) LaunchedEffect(current.nextCursor) { vm.loadMore() }
                        AppButton(
                            if (current.moreFailed) "Could not load. Try again" else "Load older moments",
                            vm::loadMore,
                            style = AppButtonStyle.Text,
                            isLoading = current.loadingMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentCard(moment: MomentResponse, author: String, photos: Map<String, PhotoLoad>, onLoadPhoto: (String) -> Unit, onReact: (ReactionType) -> Unit, onOpen: () -> Unit) {
    Card(Modifier.clickable(onClickLabel = "Open moment", onClick = onOpen), shape = AppShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
            MomentHeader(author, moment)
            moment.mediaIds.firstOrNull()?.let { MomentPhoto(it, photos[it], onLoadPhoto) }
            if (moment.mediaIds.size > 1) Text("+${moment.mediaIds.size - 1} more photos", style = MaterialTheme.typography.labelMedium)
            moment.caption?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            ReactionBar(moment.reactions, onReact)
        }
    }
}

/** Author, time and the place the author chose. The place is labelled as the author's choice (F13). */
@Composable
internal fun MomentHeader(author: String, moment: MomentResponse) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppAvatar(author)
        Column(Modifier.padding(start = AppSpacing.medium)) {
            Text(author, fontWeight = FontWeight.Bold)
            val place = moment.place?.let { " · ${it.label} (set by author)" }.orEmpty()
            Text(displayTime(moment.momentAt) + place, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(AppSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        action()
    }
}

internal fun ApiError.feedMessage(): String = when (this) {
    is ApiError.RateLimited -> friendlyMessage()
    ApiError.Network -> "Cannot reach the server. Check your connection and try again."
    is ApiError.Unexpected -> if (status == 404) "This is not available any more." else "Something went wrong."
    else -> "Something went wrong."
}
