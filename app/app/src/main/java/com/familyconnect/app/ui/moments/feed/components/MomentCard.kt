package com.familyconnect.app.ui.moments.feed.components

import android.icu.text.RelativeDateTimeFormatter
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.model.Moment
import com.familyconnect.app.R
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.FakeMomentsRepository
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppSkeleton
import com.familyconnect.app.ui.common.components.rememberTapHaptic
import androidx.compose.ui.graphics.RectangleShape
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

@Composable
internal fun MomentCard(
    moment: Moment,
    onOpen: () -> Unit,
    onReaction: (ReactionType) -> Unit,
    onComments: () -> Unit,
    onPlace: (MomentPlace) -> Unit,
    modifier: Modifier = Modifier,
    owner: MomentOwnerActions? = null,
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(onClickLabel = stringResource(R.string.moments_open_post), onClick = onOpen)) {
        MomentHeader(moment, owner)
        MomentPhoto(moment, onPlace)
        MomentActions(moment, onReaction, onComments)
        Column(
            Modifier.padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
        ) {
            MomentCaption(moment)
            if (moment.commentCount > 0) {
                Text(
                    commentsLink(moment.commentCount),
                    Modifier.clip(AppShapes.small).clickable(onClick = onComments).padding(vertical = AppSpacing.tiny),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The shape of a [MomentCard] while the Feed loads. */
@Composable
internal fun MomentCardSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Row(Modifier.padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
            AppSkeleton(Modifier.size(36.dp), CircleShape)
            Column(Modifier.padding(start = AppSpacing.medium), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppSkeleton(Modifier.size(140.dp, 14.dp))
                AppSkeleton(Modifier.size(80.dp, 12.dp))
            }
        }
        AppSkeleton(Modifier.padding(horizontal = PHOTO_MARGIN).fillMaxWidth().aspectRatio(PHOTO_ASPECT_RATIO), RectangleShape)
        AppSkeleton(Modifier.padding(AppSpacing.regular).size(220.dp, 14.dp))
    }
}

@Composable
private fun commentsLink(count: Int) = pluralStringResource(R.plurals.moments_view_comments, count, count)

@Composable
internal fun MomentHeader(
    moment: Moment,
    owner: MomentOwnerActions? = null,
    padding: PaddingValues = PaddingValues(
        start = AppSpacing.regular,
        end = if (owner != null) AppSpacing.tiny else AppSpacing.regular,
        top = AppSpacing.medium,
        bottom = AppSpacing.medium,
    ),
) {
    Row(Modifier.fillMaxWidth().padding(padding), verticalAlignment = Alignment.CenterVertically) {
        AppAvatar(moment.authorName, Modifier.size(36.dp).clip(CircleShape), moment.authorId)
        Column(Modifier.weight(1f).padding(start = AppSpacing.medium), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                Text(
                    moment.authorName,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (moment.mediaIds.size > 1) PhotoCount(moment.mediaIds.size)
            }
            Text(relativeTime(LocalContext.current, moment.momentAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (owner != null) MomentOptionsButton(owner)
    }
}

@Composable
private fun PhotoCount(count: Int) {
    val description = pluralStringResource(R.plurals.moments_photos_count, count, count)
    Row(
        Modifier.background(MaterialTheme.colorScheme.surfaceContainer, AppShapes.pill)
            .padding(horizontal = AppSpacing.small, vertical = 2.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
    ) {
        Icon(Lucide.Images, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "$count",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal data class MomentOwnerActions(val onEdit: () -> Unit, val onDelete: () -> Unit)

@Composable
private fun MomentOptionsButton(owner: MomentOwnerActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppIconButton(onClick = { open = true }, size = AppButtonSize.Small) {
            Icon(Lucide.Ellipsis, stringResource(R.string.moments_post_options), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MomentMenu(open, onDismiss = { open = false }) {
            MomentMenuItem(stringResource(R.string.moments_edit_post), Lucide.Pencil) { open = false; owner.onEdit() }
            MomentMenuItem(stringResource(R.string.moments_delete_post), Lucide.Trash2, destructive = true) { open = false; owner.onDelete() }
        }
    }
}

@Composable
internal fun MomentMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = AppShapes.small,
        containerColor = MaterialTheme.colorScheme.surface,
        content = content,
    )
}

@Composable
internal fun MomentMenuItem(label: String, icon: ImageVector, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium, color = color) },
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp), tint = color) },
        onClick = onClick,
    )
}

@Composable
internal fun MomentPhoto(moment: Moment, onPlace: (MomentPlace) -> Unit, modifier: Modifier = Modifier) {
    val mediaIds = moment.mediaIds
    val description = moment.caption ?: stringResource(R.string.moments_photo_by, moment.authorName)
    val placeholder = MaterialTheme.colorScheme.surfaceContainer
    Box(modifier.fillMaxWidth()) {
        when {
            mediaIds.size > 1 -> PhotoCarousel(mediaIds, description)
            else -> MediaImage(
                mediaIds.firstOrNull(),
                contentDescription = description,
                modifier = Modifier.padding(horizontal = PHOTO_MARGIN).fillMaxWidth().aspectRatio(PHOTO_ASPECT_RATIO).background(placeholder),
            )
        }
        moment.place?.let { place ->
            Surface(
                onClick = { onPlace(place) },
                enabled = place.hasCoordinates,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = PHOTO_MARGIN + AppSpacing.medium, bottom = AppSpacing.medium),
                shape = AppShapes.pill,
                color = Color.Black.copy(alpha = .5f),
                contentColor = Color.White,
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.MapPin, null, Modifier.size(14.dp))
                    Text(
                        place.label.ifBlank { stringResource(R.string.moments_pinned_place) },
                        Modifier.padding(start = AppSpacing.tiny).widthIn(max = 240.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoCarousel(mediaIds: List<String>, description: String) {
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val itemWidth = (maxWidth - PHOTO_MARGIN) * CAROUSEL_ITEM_FRACTION
        LazyRow(
            state = list,
            contentPadding = PaddingValues(horizontal = PHOTO_MARGIN),
            flingBehavior = rememberSnapFlingBehavior(list),
            horizontalArrangement = Arrangement.spacedBy(CAROUSEL_GAP),
        ) {
            itemsIndexed(mediaIds, key = { _, id -> id }) { index, mediaId ->
                MediaImage(
                    mediaId,
                    contentDescription = stringResource(R.string.moments_photo_position, description, index + 1, mediaIds.size),
                    modifier = Modifier.width(itemWidth).aspectRatio(PHOTO_ASPECT_RATIO)
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                )
            }
        }
    }
}

@Composable
internal fun MomentActions(
    moment: Moment,
    onReaction: (ReactionType) -> Unit,
    onComments: () -> Unit,
    padding: PaddingValues = PaddingValues(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
) {
    Row(
        Modifier.fillMaxWidth().padding(padding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val haptic = rememberTapHaptic()
        ReactionType.entries.forEach { type ->
            val selected = moment.reactions.myReaction == type
            val count = moment.reactions.counts[type] ?: 0
            Row(
                Modifier.clip(AppShapes.small)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    )
                    .clickable(onClickLabel = reactionLabel(type, count), onClick = { haptic(); onReaction(type) })
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(reactionIconRes(type, selected)),
                    contentDescription = reactionName(type),
                    modifier = Modifier.size(22.dp),
                    tint = reactionColor(type),
                )
                if (count > 0) {
                    Text(
                        "$count",
                        Modifier.padding(start = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        CountAction(Lucide.MessageCircle, stringResource(R.string.moments_comments), moment.commentCount, onComments)
    }
}

@Composable
private fun reactionName(type: ReactionType): String = stringResource(reactionNameResource(type))

@Composable
private fun reactionLabel(type: ReactionType, count: Int): String {
    val name = reactionName(type)
    return if (count > 0) {
        pluralStringResource(R.plurals.moments_reaction_action, count, name, count)
    } else {
        stringResource(R.string.moments_reaction_label, name)
    }
}

@StringRes
private fun reactionNameResource(type: ReactionType): Int = when (type) {
    ReactionType.LIKE -> R.string.moments_reaction_like
    ReactionType.LOVE -> R.string.moments_reaction_love
    ReactionType.HAHA -> R.string.moments_reaction_haha
    ReactionType.WOW -> R.string.moments_reaction_wow
    ReactionType.SAD -> R.string.moments_reaction_sad
}

@Composable
internal fun MomentCaption(moment: Moment) {
    moment.caption?.takeIf { it.isNotBlank() }?.let { caption ->
        Text(caption, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun CountAction(icon: ImageVector, label: String, count: Int, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        Modifier.clip(AppShapes.small).clickable(onClickLabel = label, onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (count > 0) Text("$count", Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Icon(icon, label, Modifier.size(24.dp), tint = tint)
    }
}

internal fun relativeTime(context: Context, at: Instant, now: Instant = Instant.now()): String {
    val date = minOf(at, now)
    val age = Duration.between(date, now)
    val locale = context.resources.configuration.locales[0]
    val formatter = RelativeDateTimeFormatter.getInstance(locale)
    return when {
        age < Duration.ofMinutes(1) -> context.getString(R.string.context_just_now)
        age < Duration.ofHours(1) -> formatter.format(
            age.toMinutes().toDouble(),
            RelativeDateTimeFormatter.Direction.LAST,
            RelativeDateTimeFormatter.RelativeUnit.MINUTES,
        )
        age < Duration.ofHours(24) -> formatter.format(
            age.toHours().toDouble(),
            RelativeDateTimeFormatter.Direction.LAST,
            RelativeDateTimeFormatter.RelativeUnit.HOURS,
        )
        else -> {
            val zone = ZoneId.systemDefault()
            val days = ChronoUnit.DAYS.between(date.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate()).coerceAtLeast(1)
            if (days < 7) {
                if (days == 1L) {
                    formatter.format(RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
                        .replaceFirstChar { it.titlecase(locale) }
                } else {
                    formatter.format(
                        days.toDouble(),
                        RelativeDateTimeFormatter.Direction.LAST,
                        RelativeDateTimeFormatter.RelativeUnit.DAYS,
                    )
                }
            } else {
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                    .format(date.atZone(zone).toLocalDate())
            }
        }
    }
}

@Preview
@Composable
private fun MomentCardPreview() {
    FamilyConnectTheme {
        MomentCard(
            moment = FakeMomentsRepository.sampleMoments().single(),
            onOpen = {},
            onReaction = {},
            onComments = {},
            onPlace = {},
        )
    }
}

private const val PHOTO_ASPECT_RATIO = 4f / 5f
private const val CAROUSEL_ITEM_FRACTION = .9f
private val CAROUSEL_GAP = 4.dp

private val PHOTO_MARGIN = 8.dp
