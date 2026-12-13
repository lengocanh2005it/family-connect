package com.familyconnect.app.ui.moments.albums

import com.familyconnect.app.model.Moment
import java.time.YearMonth

internal data class AlbumTile(
    val moment: Moment,
    val mediaId: String?,
    val extraPhotoCount: Int,
)

internal sealed interface AlbumsUiState {
    data object Loading : AlbumsUiState

    data class Content(
        val tiles: List<AlbumTile>,
        val canLoadMore: Boolean = false,
        val loadingMore: Boolean = false,
        val pageError: String? = null,
        val selectedMonth: YearMonth? = null,
        val selectedPosterId: String? = null,
        val selectedPlace: String? = null,
        val posters: List<AlbumPosterOption> = emptyList(),
        val places: List<String> = emptyList(),
        val allMoments: List<Moment> = emptyList(),
    ) : AlbumsUiState

    data class Empty(val noFamily: Boolean = false) : AlbumsUiState

    data class Error(val message: String) : AlbumsUiState
}

internal data class AlbumPosterOption(val id: String, val name: String)

internal val AlbumsUiState.Content.filtersActive: Boolean
    get() = selectedMonth != null || selectedPosterId != null || selectedPlace != null
