package com.familyconnect.app.ui.moments.feed.components

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Instant

@Composable
internal fun MomentCard(
    moment: Moment,
    onLike: () -> Unit,
    onComments: () -> Unit,
    onPlace: (MomentPlace) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        MomentHeader(moment)
        MomentPhoto(moment, onPlace)
        MomentActions(moment, onLike, onComments)
        Column(
            Modifier.padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MomentCaption(moment)
            if (moment.comments.isNotEmpty()) {
                Text(
                    "View all ${moment.comments.size} comments",
                    Modifier.clickable(onClick = onComments),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun MomentHeader(moment: Moment) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(moment.authorName, Modifier.size(40.dp).clip(CircleShape))
        Column(Modifier.weight(1f).padding(start = AppSpacing.medium)) {
            Text(moment.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(relativeTime(moment.momentAt).uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun MomentPhoto(moment: Moment, onPlace: (MomentPlace) -> Unit) {
    val seed = moment.mediaIds.firstOrNull() ?: moment.id
    Box(Modifier.fillMaxWidth().aspectRatio(artworkAspectRatio(seed))) {
        MomentArtwork(seed, Modifier.fillMaxSize())
        moment.place?.let { place ->
            Surface(
                onClick = { onPlace(place) },
                enabled = place.hasCoordinates,
                modifier = Modifier.align(Alignment.BottomStart).padding(AppSpacing.medium),
                shape = CircleShape,
                color = Color.Black.copy(alpha = .5f),
                contentColor = Color.White,
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.MapPin, null, Modifier.size(14.dp))
                    Text(
                        place.label,
                        Modifier.padding(start = 4.dp).widthIn(max = 240.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MomentActions(moment: Moment, onLike: () -> Unit, onComments: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val liked = moment.reactions.myReaction != null
        CountAction(
            Lucide.Heart,
            if (liked) "Remove like" else "Like",
            moment.reactions.total,
            onLike,
            tint = if (liked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(AppSpacing.small))
        CountAction(Lucide.MessageCircle, "Comments", moment.comments.size, onComments)
    }
}

@Composable
internal fun MomentCaption(moment: Moment) {
    moment.caption?.takeIf { it.isNotBlank() }?.let { caption ->
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(moment.authorName) }
                append("  ")
                append(caption)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CountAction(icon: ImageVector, label: String, count: Int, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        Modifier.clip(AppShapes.small).clickable(onClickLabel = label, onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, Modifier.size(26.dp), tint = tint)
        if (count > 0) Text("$count", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

internal fun relativeTime(at: Instant): String =
    DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
