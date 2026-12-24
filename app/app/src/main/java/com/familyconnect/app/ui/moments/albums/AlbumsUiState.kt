package com.familyconnect.app.ui.moments.albums

import com.familyconnect.app.model.Moment
import com.familyconnect.app.ui.common.model.UiText
import java.time.YearMonth
import java.time.ZoneId

internal data class AlbumTile(
    val moment: Moment,
    val mediaId: String?,
    val extraPhotoCount: Int,
)

internal sealed interface AlbumsUiState {
    data object Loading : AlbumsUiState

    data class Content(
        val tiles: List<AlbumTile>,
        val paging: AlbumPaging = AlbumPaging(),
        val filters: AlbumFilters = AlbumFilters(),
        val posters: List<AlbumPosterOption> = emptyList(),
        val places: List<String> = emptyList(),
        val allMoments: List<Moment> = emptyList(),
    ) : AlbumsUiState

    data class Empty(val noFamily: Boolean = false) : AlbumsUiState

    data class Error(val message: UiText) : AlbumsUiState
}

internal data class AlbumPaging(
    val canLoadMore: Boolean = false,
    val loadingMore: Boolean = false,
    val pageError: UiText? = null,
)

internal data class AlbumFilters(
    val month: YearMonth? = null,
    val posterId: String? = null,
    val place: String? = null,
)

internal data class AlbumPosterOption(val id: String, val name: String)

internal object AlbumContent {
    fun from(
        moments: List<Moment>,
        paging: AlbumPaging,
        filters: AlbumFilters,
        timeZone: ZoneId,
    ): AlbumsUiState.Content {
        val sorted = moments.sortedWith(
            compareByDescending<Moment> { it.momentAt }.thenByDescending { it.createdAt },
        )
        val filtered = sorted.filter { moment ->
            (filters.month == null || YearMonth.from(moment.momentAt.atZone(timeZone)) == filters.month) &&
                (filters.posterId == null || moment.authorId == filters.posterId) &&
                (filters.place == null || moment.place?.label == filters.place)
        }
        return AlbumsUiState.Content(
            tiles = filtered.map { moment ->
                AlbumTile(
                    moment = moment,
                    mediaId = moment.mediaIds.firstOrNull()?.takeIf { it.isNotBlank() },
                    extraPhotoCount = (moment.mediaIds.size - 1).coerceAtLeast(0),
                )
            },
            paging = paging,
            filters = filters,
            posters = sorted.distinctBy { it.authorId }
                .map { AlbumPosterOption(it.authorId, it.authorName) }
                .sortedBy { it.name },
            places = sorted.mapNotNull { it.place?.label }.distinct().sorted(),
            allMoments = sorted,
        )
    }
}
