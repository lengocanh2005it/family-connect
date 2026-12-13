package com.familyconnect.app.ui.moments.albums

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.repository.momentsrepository.FakeMomentsRepository
import com.familyconnect.app.repository.momentsrepository.ME
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean) = result
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }

    private val families = FakeFamilies(ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER))))

    private fun moment(
        id: String,
        momentAt: String,
        authorId: String = ME,
        authorName: String = "Minh",
        place: MomentPlace? = MomentPlace("Da Lat", 11.9404, 108.4583),
        mediaIds: List<String> = listOf("$id-media"),
    ) = Moment(
        id = id,
        familyId = "family-1",
        authorId = authorId,
        authorName = authorName,
        caption = "Caption $id",
        place = place,
        mediaIds = mediaIds,
        momentAt = Instant.parse(momentAt),
        createdAt = Instant.parse("2026-12-02T09:00:00Z"),
        updatedAt = Instant.parse("2026-12-02T09:00:00Z"),
        reactions = ReactionSummary(),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun firstPageLoadsNewestMomentsFirstAndWaitsForTheUserToLoadMore() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(
                null to (
                    listOf(
                        moment("old", "2026-11-01T09:00:00Z"),
                        moment("new", "2026-12-02T09:00:00Z"),
                    ) to "older-page"
                    ),
            ),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)

        vm.state.test {
            assertTrue(awaitItem() is AlbumsUiState.Loading)
            advanceUntilIdle()

            val content = awaitItem() as AlbumsUiState.Content
            assertEquals(listOf("new", "old"), content.tiles.map { it.moment.id })
            assertTrue(content.canLoadMore)
            assertEquals(listOf("family-1"), repo.refreshCalls)
            assertTrue(repo.loadMoreCursors.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun loadMoreAppendsTheOlderPageOncePerUserAction() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(
                null to (listOf(moment("new", "2026-12-02T09:00:00Z")) to "older-page"),
                "older-page" to (listOf(moment("old", "2026-11-01T09:00:00Z")) to null),
            ),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        vm.loadMore()
        advanceUntilIdle()

        val content = vm.state.value as AlbumsUiState.Content
        assertEquals(listOf("new", "old"), content.tiles.map { it.moment.id })
        assertEquals(listOf("older-page"), repo.loadMoreCursors)
        assertTrue(!content.canLoadMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("older-page"), repo.loadMoreCursors)
    }

    @Test
    fun filtersCombineAndAMomentWithoutAPlaceStaysVisibleByMonthOrPoster() = runTest(dispatcher) {
        val zone = ZoneId.systemDefault()
        val december = YearMonth.of(2026, 12)
        val noPlace = moment("no-place", "2026-12-03T09:00:00Z", place = null)
        val anotherPoster = moment(
            "other-poster",
            "2026-12-04T09:00:00Z",
            authorId = "other",
            authorName = "Lan",
            place = MomentPlace("Da Lat", null, null),
        )
        val november = moment("november", "2026-11-04T09:00:00Z", place = MomentPlace("Ha Noi", null, null))
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(noPlace, anotherPoster, november) to null)),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        vm.selectMonth(december)
        advanceUntilIdle()
        val decemberTiles = (vm.state.value as AlbumsUiState.Content).tiles
        assertEquals(setOf("no-place", "other-poster"), decemberTiles.map { it.moment.id }.toSet())
        assertEquals(december, (vm.state.value as AlbumsUiState.Content).selectedMonth)

        vm.selectPoster("other")
        advanceUntilIdle()
        val posterTiles = (vm.state.value as AlbumsUiState.Content).tiles
        assertEquals(listOf("other-poster"), posterTiles.map { it.moment.id })
        assertEquals("other", (vm.state.value as AlbumsUiState.Content).selectedPosterId)

        vm.selectPoster(null)
        vm.selectPlace("Da Lat")
        advanceUntilIdle()
        val placeTiles = (vm.state.value as AlbumsUiState.Content).tiles
        assertEquals(listOf("other-poster"), placeTiles.map { it.moment.id })
        assertEquals("Da Lat", (vm.state.value as AlbumsUiState.Content).selectedPlace)

        vm.selectMonth(null)
        advanceUntilIdle()
        assertEquals(listOf("other-poster"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })
        assertEquals(zone, vm.zone)
    }

    @Test
    fun anEmptyFilteredResultKeepsTheLoadedPageAndOffersClearingFilters() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("new", "2026-12-02T09:00:00Z")) to null)),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        vm.selectPoster("missing")
        advanceUntilIdle()

        val content = vm.state.value as AlbumsUiState.Content
        assertTrue(content.tiles.isEmpty())
        assertTrue(content.filtersActive)

        vm.clearFilters()
        advanceUntilIdle()
        assertEquals(listOf("new"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })
    }

    @Test
    fun filtersSurviveARecreatedViewModelThroughSavedState() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("new", "2026-12-02T09:00:00Z")) to null)),
            profileId = ME,
        )
        val saved = SavedStateHandle()
        AlbumsViewModel(saved, repo, families)
        advanceUntilIdle()
        saved["albums.month"] = "2026-12"

        val recreated = AlbumsViewModel(saved, repo, families)
        advanceUntilIdle()

        assertEquals(YearMonth.of(2026, 12), (recreated.state.value as AlbumsUiState.Content).selectedMonth)
    }

    @Test
    fun noFamilyShowsTheNoFamilyEmptyStateWithoutCallingMoments() = runTest(dispatcher) {
        families.result = ApiResult.Success(emptyList())
        val repo = FakeMomentsRepository(profileId = ME)
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        assertTrue((vm.state.value as AlbumsUiState.Empty).noFamily)
        assertTrue(repo.refreshCalls.isEmpty())
    }

    @Test
    fun a404BecomesTheNoFamilyEmptyStateAndTheNextRetryChecksMembershipAgain() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(profileId = ME)
        repo.refreshError = ApiError.Unexpected(404, null)
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()
        assertTrue(vm.state.value is AlbumsUiState.Empty)

        families.result = ApiResult.Success(emptyList())
        vm.refresh()
        advanceUntilIdle()
        assertTrue((vm.state.value as AlbumsUiState.Empty).noFamily)
        assertEquals(listOf("family-1"), repo.refreshCalls)
    }

    @Test
    fun networkFailureShowsAnErrorAndRetryRecoversTheGrid() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(profileId = ME)
        repo.refreshError = ApiError.Network
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()
        assertTrue(vm.state.value is AlbumsUiState.Error)

        repo.refreshError = null
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("preview-1"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })
    }

    @Test
    fun aMomentWithoutMediaKeepsATileWithNoMediaId() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("text-only", "2026-12-02T09:00:00Z", mediaIds = emptyList())) to null)),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        val tile = (vm.state.value as AlbumsUiState.Content).tiles.single()
        assertEquals(null, tile.mediaId)
        assertEquals(0, tile.extraPhotoCount)
    }

    @Test
    fun anEmptyMediaIdIsTreatedAsMissingMedia() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("blank-id", "2026-12-02T09:00:00Z", mediaIds = listOf(""))) to null)),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        assertEquals(null, (vm.state.value as AlbumsUiState.Content).tiles.single().mediaId)
    }

    @Test
    fun deletingAMomentRemovesItsTile() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(
                null to (
                    listOf(
                        moment("keep", "2026-12-01T09:00:00Z"),
                        moment("delete", "2026-12-02T09:00:00Z"),
                    ) to null
                    ),
            ),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()
        assertEquals(listOf("delete", "keep"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })

        repo.deleteMoment("delete")
        advanceUntilIdle()

        assertEquals(listOf("keep"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })
    }

    @Test
    fun openingAlbumsWithCachedMomentsReusesTheSharedCacheWithoutRefreshing() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("cached", "2026-12-02T09:00:00Z")) to null)),
            profileId = ME,
        )
        repo.refresh("family-1")

        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        assertEquals(listOf("family-1"), repo.refreshCalls)
        assertEquals(listOf("cached"), (vm.state.value as AlbumsUiState.Content).tiles.map { it.moment.id })
    }

    @Test
    fun aFailedNextPageKeepsLoadedTilesAndCanBeRetried() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(
                null to (listOf(moment("new", "2026-12-02T09:00:00Z")) to "older-page"),
                "older-page" to (listOf(moment("old", "2026-11-01T09:00:00Z")) to null),
            ),
            profileId = ME,
        )
        repo.loadMoreError = ApiError.Network
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        vm.loadMore()
        advanceUntilIdle()

        val failed = vm.state.value as AlbumsUiState.Content
        assertEquals(listOf("new"), failed.tiles.map { it.moment.id })
        assertTrue(failed.pageError != null)
        assertTrue(failed.canLoadMore)

        repo.loadMoreError = null
        vm.loadMore()
        advanceUntilIdle()

        val recovered = vm.state.value as AlbumsUiState.Content
        assertEquals(listOf("new", "old"), recovered.tiles.map { it.moment.id })
        assertEquals(null, recovered.pageError)
    }

    @Test
    fun a404OnTheNextPageLeavesTheNoFamilyState() = runTest(dispatcher) {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment("new", "2026-12-02T09:00:00Z")) to "older-page")),
            profileId = ME,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        advanceUntilIdle()

        repo.loadMoreError = ApiError.Unexpected(404, null)
        vm.loadMore()
        advanceUntilIdle()

        assertTrue((vm.state.value as AlbumsUiState.Empty).noFamily)
    }
}
