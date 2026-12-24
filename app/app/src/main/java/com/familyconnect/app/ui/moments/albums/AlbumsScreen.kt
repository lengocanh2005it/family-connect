package com.familyconnect.app.ui.moments.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Images
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.model.Moment
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
import com.familyconnect.app.ui.moments.feed.components.MediaImage
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import com.familyconnect.app.ui.common.model.resolve
import java.util.Locale

@Composable
internal fun AlbumsScreen(
    vm: AlbumsViewModel,
    onBack: () -> Unit,
    onOpenMoment: (Moment) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

    Column(Modifier.fillMaxSize().appBackground().safeDrawingPadding()) {
        AppHeader(stringResource(R.string.moments_albums), onBack)
        when (val current = state) {
            AlbumsUiState.Loading -> Unit
            is AlbumsUiState.Empty -> AlbumsNotice(
                title = if (current.noFamily) stringResource(R.string.moments_no_family) else stringResource(R.string.moments_no_moments),
                text = if (current.noFamily) {
                    stringResource(R.string.moments_join_family)
                } else {
                    stringResource(R.string.moments_no_photos)
                },
            )
            is AlbumsUiState.Error -> AlbumsNotice(
                title = stringResource(R.string.moments_load_albums),
                text = current.message.resolve(),
                action = stringResource(R.string.moments_try_again),
                onAction = vm::refresh,
            )
            is AlbumsUiState.Content -> AlbumGrid(
                content = current,
                gridState = gridState,
                vm = vm,
                locale = locale,
                onOpenMoment = onOpenMoment,
            )
        }
    }
    AppLoadingOverlay(isLoading = state is AlbumsUiState.Loading)
}

@Composable
private fun AlbumGrid(
    content: AlbumsUiState.Content,
    gridState: LazyGridState,
    vm: AlbumsViewModel,
    locale: Locale,
    onOpenMoment: (Moment) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        AlbumFilters(content, vm, locale)
        LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                modifier = Modifier.fillMaxSize().testTag("album-grid"),
                contentPadding = PaddingValues(AppSpacing.small),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
            ) {
                if (content.tiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    if (content.filters != AlbumFilters()) {
                        AlbumsNotice(
                            title = stringResource(R.string.moments_no_matching),
                            text = stringResource(R.string.moments_filter_hint),
                            action = stringResource(R.string.moments_clear_filters),
                            onAction = vm::clearFilters,
                        )
                    } else {
                        AlbumsNotice(
                            title = stringResource(R.string.moments_no_moments),
                            text = stringResource(R.string.moments_no_photos),
                        )
                    }
                }
                items(content.tiles, key = { it.moment.id }) { tile ->
                    AlbumTileCard(tile) { onOpenMoment(tile.moment) }
                }
                if (content.paging.canLoadMore || content.paging.loadingMore || content.paging.pageError != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(AppSpacing.regular), contentAlignment = Alignment.Center) {
                        when {
                            content.paging.loadingMore -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            content.paging.pageError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    content.paging.pageError!!.resolve(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                AppButton(stringResource(R.string.moments_try_again), vm::loadMore, style = AppButtonStyle.TextOnly)
                            }
                            else -> AppButton(stringResource(R.string.moments_load_more), vm::loadMore, style = AppButtonStyle.TextOnly)
                        }
                    }
                }
            }
    }
}

@Composable
private fun AlbumFilters(content: AlbumsUiState.Content, vm: AlbumsViewModel, locale: Locale) {
    val monthFormatter = DateTimeFormatter.ofPattern("MM/yyyy", locale)
    val selectedPlaceLabel = content.filters.place?.let { place ->
        if (place.isBlank()) stringResource(R.string.moments_pinned_place) else place
    } ?: stringResource(R.string.moments_place)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        FilterMenu(
            label = content.filters.month?.format(monthFormatter) ?: stringResource(R.string.moments_month),
            selected = content.filters.month != null,
        ) { close ->
            MenuItem(stringResource(R.string.moments_all_months), content.filters.month == null) { vm.selectMonth(null); close() }
            content.allMoments.map { YearMonth.from(it.momentAt.atZone(vm.timeZone)) }.distinct().sortedDescending().forEach { month ->
                MenuItem(month.format(monthFormatter), month == content.filters.month) {
                    vm.selectMonth(month)
                    close()
                }
            }
        }
        FilterMenu(
            label = content.posters.firstOrNull { it.id == content.filters.posterId }?.name ?: stringResource(R.string.moments_poster),
            selected = content.filters.posterId != null,
        ) { close ->
            MenuItem(stringResource(R.string.moments_everyone), content.filters.posterId == null) { vm.selectPoster(null); close() }
            content.posters.forEach { poster ->
                MenuItem(poster.name, poster.id == content.filters.posterId) {
                    vm.selectPoster(poster.id)
                    close()
                }
            }
        }
        FilterMenu(label = selectedPlaceLabel, selected = content.filters.place != null) { close ->
            MenuItem(stringResource(R.string.moments_every_place), content.filters.place == null) { vm.selectPlace(null); close() }
            content.places.forEach { place ->
                MenuItem(place.ifBlank { stringResource(R.string.moments_pinned_place) }, place == content.filters.place) {
                    vm.selectPlace(place)
                    close()
                }
            }
        }
    }
}

@Composable
private fun FilterMenu(
    label: String,
    selected: Boolean,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppChoiceChip(text = label, selected = selected, onClick = { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            content { open = false }
        }
    }
}

@Composable
private fun MenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun AlbumTileCard(tile: AlbumTile, onClick: () -> Unit) {
    val moment = tile.moment
    val momentDescription = moment.caption ?: stringResource(R.string.moments_moment_by, moment.authorName)
    val photoDescription = if (tile.extraPhotoCount > 0) {
        pluralStringResource(R.plurals.moments_photos_count, tile.extraPhotoCount + 1, tile.extraPhotoCount + 1)
    } else null
    val description = listOfNotNull(momentDescription, photoDescription).joinToString(", ")
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(AppShapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = stringResource(R.string.moments_open), onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        if (tile.mediaId != null) {
            MediaImage(tile.mediaId, moment.caption, Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.fillMaxSize().padding(AppSpacing.small),
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Lucide.Images, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    moment.caption ?: moment.authorName,
                    Modifier.padding(top = AppSpacing.tiny),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (tile.extraPhotoCount > 0) {
            Text(
                "+${tile.extraPhotoCount}",
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.tiny)
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = .6f), AppShapes.pill)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.inverseOnSurface,
            )
        }
    }
}

@Composable
private fun AlbumsNotice(
    title: String,
    text: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(AppSpacing.screen),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Lucide.Images, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, Modifier.padding(top = AppSpacing.regular), style = MaterialTheme.typography.titleMedium)
        Text(
            text,
            Modifier.padding(top = AppSpacing.small),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null && onAction != null) {
            AppButton(action, onAction, modifier = Modifier.padding(top = AppSpacing.regular), style = AppButtonStyle.TextOnly)
        }
    }
}
