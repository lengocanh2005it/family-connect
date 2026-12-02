package com.familyconnect.app.ui.moments.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.components.MomentActions
import com.familyconnect.app.ui.moments.feed.components.MomentCaption
import com.familyconnect.app.ui.moments.feed.components.MomentHeader
import com.familyconnect.app.ui.moments.feed.components.MomentPhoto
import com.familyconnect.app.ui.moments.feed.components.relativeTime
import java.util.Locale

@Composable
internal fun MomentDetailScreen(vm: MomentDetailViewModel, onBack: () -> Unit, onPlace: (MomentPlace) -> Unit) {
    val moment by vm.moment.collectAsStateWithLifecycle()
    val current = moment
    if (current == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var draft by rememberSaveable { mutableStateOf("") }
    val inputFocus = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        AppHeader("${current.authorName}'s post", onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = AppSpacing.regular)) {
            item { MomentHeader(current) }
            item { MomentPhoto(current, onPlace) }
            current.place?.let { place -> item { PlaceRow(place, onClick = { onPlace(place) }) } }
            item { MomentActions(current, onLike = vm::toggleLike, onComments = { inputFocus.requestFocus() }) }
            item { Box(Modifier.padding(horizontal = AppSpacing.regular)) { MomentCaption(current) } }
            item {
                HorizontalDivider(Modifier.padding(top = AppSpacing.regular))
                Text(
                    "Comments",
                    Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (current.comments.isEmpty()) item {
                Text(
                    "No comments yet. Be the first to comment.",
                    Modifier.padding(horizontal = AppSpacing.regular),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(current.comments, key = { it.id }) { comment -> CommentRow(comment) }
        }

        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTextField(
                draft,
                { draft = it },
                "Write a comment…",
                Modifier.weight(1f).focusRequester(inputFocus),
                singleLine = false,
                maxLines = 4,
            )
            AppIconButton(
                onClick = { vm.sendComment(draft); draft = "" },
                enabled = draft.isNotBlank(),
            ) { Icon(Lucide.Send, "Send comment") }
        }
    }
}

@Composable
private fun PlaceRow(place: MomentPlace, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = place.hasCoordinates, onClick = onClick).padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.MapPin, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = AppSpacing.medium)) {
            Text(place.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (place.lat != null && place.lon != null) {
                Text(
                    String.format(Locale.US, "%.6f, %.6f", place.lat, place.lon),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (place.hasCoordinates) Text("View on map", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun CommentRow(comment: MomentComment) {
    Row(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = 6.dp)) {
        AppAvatar(comment.authorName, Modifier.size(36.dp).clip(CircleShape))
        Column(Modifier.padding(start = AppSpacing.small).weight(1f)) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(comment.authorName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                relativeTime(comment.createdAt),
                Modifier.padding(start = 12.dp, top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
