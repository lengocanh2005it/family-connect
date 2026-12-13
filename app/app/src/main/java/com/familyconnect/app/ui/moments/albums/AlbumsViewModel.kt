package com.familyconnect.app.ui.moments.albums

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class AlbumsLoadStatus(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val noFamily: Boolean = false,
    val error: String? = null,
    val canLoadMore: Boolean = false,
    val pageError: String? = null,
)

private const val MONTH_KEY = "albums.month"
private const val POSTER_KEY = "albums.poster"
private const val PLACE_KEY = "albums.place"

@HiltViewModel
internal class AlbumsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val families: FamilyRepository,
) : ViewModel() {
    private val status = MutableStateFlow(AlbumsLoadStatus(loading = true))
    private val selectedMonthText = savedState.getStateFlow<String?>(MONTH_KEY, null)
    private val selectedPosterId = savedState.getStateFlow<String?>(POSTER_KEY, null)
    private val selectedPlace = savedState.getStateFlow<String?>(PLACE_KEY, null)
    private var familyId: String? = null
    private var job: Job? = null
    internal val zone: ZoneId = ZoneId.systemDefault()

    val state: StateFlow<AlbumsUiState> = combine(
        repository.moments,
        status,
        selectedMonthText,
        selectedPosterId,
        selectedPlace,
    ) { moments, load, monthText, poster, place ->
        val month = monthText?.let(YearMonth::parse)
        when {
            load.noFamily -> AlbumsUiState.Empty(noFamily = true)
            load.loading && moments.isEmpty() -> AlbumsUiState.Loading
            load.error != null && moments.isEmpty() -> AlbumsUiState.Error(load.error)
            moments.isEmpty() -> AlbumsUiState.Empty()
            else -> {
                val sorted = moments.sortedWith(
                    compareByDescending<Moment> { it.momentAt }.thenByDescending { it.createdAt },
                )
                val filtered = sorted.filter { moment ->
                    (month == null || YearMonth.from(moment.momentAt.atZone(zone)) == month) &&
                        (poster == null || moment.authorId == poster) &&
                        (place == null || moment.place?.label == place)
                }
                AlbumsUiState.Content(
                    tiles = filtered.map { moment ->
                        AlbumTile(
                            moment = moment,
                            mediaId = moment.mediaIds.firstOrNull()?.takeIf { it.isNotBlank() },
                            extraPhotoCount = (moment.mediaIds.size - 1).coerceAtLeast(0),
                        )
                    },
                    canLoadMore = load.canLoadMore,
                    loadingMore = load.loadingMore,
                    pageError = load.pageError,
                    selectedMonth = month,
                    selectedPosterId = poster,
                    selectedPlace = place,
                    posters = sorted.distinctBy { it.authorId }
                        .map { AlbumPosterOption(it.authorId, it.authorName) }
                        .sortedBy { it.name },
                    places = sorted.mapNotNull { it.place?.label }.distinct().sorted(),
                    allMoments = sorted,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AlbumsUiState.Loading)

    init {
        if (repository.moments.value.isEmpty()) {
            refresh()
        } else {
            status.value = AlbumsLoadStatus(canLoadMore = repository.hasMore)
        }
    }

    fun refresh() {
        if (job?.isActive == true) return
        status.update { it.copy(loading = true, noFamily = false, error = null) }
        job = viewModelScope.launch {
            val family = familyId ?: when (val result = families.list()) {
                is ApiResult.Failure -> return@launch fail(result.error)
                is ApiResult.Success -> result.value.singleOrNull()?.id?.also { familyId = it }
                    ?: return@launch status.update { AlbumsLoadStatus(noFamily = true) }
            }
            when (val result = repository.refresh(family)) {
                is ApiResult.Failure -> fail(result.error)
                is ApiResult.Success -> status.value = AlbumsLoadStatus(canLoadMore = repository.hasMore)
            }
        }
    }

    fun loadMore() {
        if (job?.isActive == true || !repository.hasMore) return
        status.update { it.copy(loadingMore = true, error = null) }
        job = viewModelScope.launch {
            when (val result = repository.loadMore()) {
                is ApiResult.Failure -> {
                    if ((result.error as? ApiError.Unexpected)?.status == 404) {
                        familyId = null
                        status.value = AlbumsLoadStatus(noFamily = true)
                    } else {
                        status.update {
                            it.copy(
                                loadingMore = false,
                                canLoadMore = repository.hasMore,
                                pageError = "Couldn’t load more moments.",
                            )
                        }
                    }
                }
                is ApiResult.Success -> status.update {
                    it.copy(loadingMore = false, canLoadMore = repository.hasMore, pageError = null)
                }
            }
        }
    }

    fun selectMonth(month: YearMonth?) {
        savedState[MONTH_KEY] = month?.toString()
    }

    fun selectPoster(posterId: String?) {
        savedState[POSTER_KEY] = posterId
    }

    fun selectPlace(place: String?) {
        savedState[PLACE_KEY] = place
    }

    fun clearFilters() {
        savedState[MONTH_KEY] = null
        savedState[POSTER_KEY] = null
        savedState[PLACE_KEY] = null
    }

    private fun fail(error: ApiError) {
        if ((error as? ApiError.Unexpected)?.status == 404) {
            familyId = null
            status.value = AlbumsLoadStatus(noFamily = true)
            return
        }
        status.value = AlbumsLoadStatus(
            error = when (error) {
                ApiError.Network -> "No connection. Try again."
                ApiError.Unauthorized -> "Your session has expired. Sign in again."
                else -> "Unable to load albums right now."
            },
            canLoadMore = repository.hasMore,
            loadingMore = false,
        )
    }
}
