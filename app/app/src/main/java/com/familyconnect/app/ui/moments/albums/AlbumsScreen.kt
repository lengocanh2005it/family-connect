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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Images
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.model.Moment
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppLoadingOverlay
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.components.MediaImage
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import com.familyconnect.app.ui.common.model.resolve

@Composable
internal fun AlbumsScreen(
    vm: AlbumsViewModel,
    onBack: () -> Unit,
    onOpenMoment: (Moment) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        AppHeader("Albums", onBack)
        when (val current = state) {
            AlbumsUiState.Loading -> Unit
            is AlbumsUiState.Empty -> AlbumsNotice(
                title = if (current.noFamily) "No family yet" else "No moments yet",
                text = if (current.noFamily) {
                    "Create or join a family to share moments."
                } else {
                    "Moments with photos will appear here."
                },
            )
            is AlbumsUiState.Error -> AlbumsNotice(
                title = "Couldn’t load albums",
                text = current.message.resolve(),
                action = "Try again",
                onAction = vm::refresh,
            )
            is AlbumsUiState.Content -> AlbumGrid(
                content = current,
                gridState = gridState,
                vm = vm,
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
    onOpenMoment: (Moment) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        AlbumFilters(content, vm)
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
                            title = "No matching moments",
                            text = "Try another month, poster or place.",
                            action = "Clear filters",
                            onAction = vm::clearFilters,
                        )
                    } else {
                        AlbumsNotice(
                            title = "No moments yet",
                            text = "Moments with photos will appear here.",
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
                                AppButton("Try again", vm::loadMore, style = AppButtonStyle.TextOnly)
                            }
                            else -> AppButton("Load more", vm::loadMore, style = AppButtonStyle.TextOnly)
                        }
                    }
                }
            }
    }
}

@Composable
private fun AlbumFilters(content: AlbumsUiState.Content, vm: AlbumsViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        FilterMenu(
            label = content.filters.month?.format(DateTimeFormatter.ofPattern("MM/yyyy")) ?: "Month",
            selected = content.filters.month != null,
        ) { close ->
            MenuItem("All months", content.filters.month == null) { vm.selectMonth(null); close() }
            content.allMoments.map { YearMonth.from(it.momentAt.atZone(vm.timeZone)) }.distinct().sortedDescending().forEach { month ->
                MenuItem(month.format(DateTimeFormatter.ofPattern("MM/yyyy")), month == content.filters.month) {
                    vm.selectMonth(month)
                    close()
                }
            }
        }
        FilterMenu(
            label = content.posters.firstOrNull { it.id == content.filters.posterId }?.name ?: "Poster",
            selected = content.filters.posterId != null,
        ) { close ->
            MenuItem("Everyone", content.filters.posterId == null) { vm.selectPoster(null); close() }
            content.posters.forEach { poster ->
                MenuItem(poster.name, poster.id == content.filters.posterId) {
                    vm.selectPoster(poster.id)
                    close()
                }
            }
        }
        FilterMenu(label = content.filters.place ?: "Place", selected = content.filters.place != null) { close ->
            MenuItem("Every place", content.filters.place == null) { vm.selectPlace(null); close() }
            content.places.forEach { place ->
                MenuItem(place, place == content.filters.place) {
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
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(AppShapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "Open moment", onClick = onClick)
            .semantics {
                contentDescription = buildString {
                    append(moment.caption ?: "Moment by ${moment.authorName}")
                    if (tile.extraPhotoCount > 0) append(", ${tile.extraPhotoCount + 1} photos")
                }
            },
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
