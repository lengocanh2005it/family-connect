package com.familyconnect.app.ui.moments.albums

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.R
import com.familyconnect.app.repository.momentsrepository.FakeMomentsRepository
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AlbumsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val me = "01920000-0000-7000-8000-000000000001"
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val families = object : FamilyRepository {
        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean) =
            ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER)))
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }

    private val moment = Moment(
        id = "moment-1",
        familyId = "family-1",
        authorId = me,
        authorName = "Minh",
        caption = "Sunset",
        place = null,
        mediaIds = listOf("media-1", "media-2"),
        momentAt = Instant.parse("2026-12-02T09:00:00Z"),
        createdAt = Instant.parse("2026-12-02T09:00:00Z"),
        updatedAt = Instant.parse("2026-12-02T09:00:00Z"),
        reactions = ReactionSummary(),
    )

    @Test
    fun lazyGridShowsEveryLoadedTileWithItsExtraPhotoBadgeAndOpensTheMoment() {
        var opened: Moment? = null
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment) to null)),
            profileId = me,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)

        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MaterialTheme {
                    AlbumsScreen(vm, onBack = {}, onOpenMoment = { opened = it })
                }
            }
        }
        compose.waitUntil(5_000) { compose.onNodeWithTag("album-grid").isDisplayed() }

        compose.onNodeWithText("+1").assertIsDisplayed()
        val photos = context.resources.getQuantityString(R.plurals.moments_photos_count, 2, 2)
        compose.onNodeWithContentDescription("Sunset, $photos").performClick()
        assertEquals("moment-1", opened?.id)
    }

    @Test
    fun placeFilterNarrowsTheGrid() {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment) to null)),
            profileId = me,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)

        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MaterialTheme {
                    AlbumsScreen(vm, onBack = {}, onOpenMoment = {})
                }
            }
        }
        val place = context.getString(R.string.moments_place)
        val everyPlace = context.getString(R.string.moments_every_place)
        compose.waitUntil(5_000) { compose.onNodeWithText(place).isDisplayed() }
        compose.onNodeWithText(place).performClick()
        compose.onNodeWithText(everyPlace).assertIsDisplayed()
        compose.onNodeWithText(everyPlace).performClick()
        compose.onNodeWithText("+1").assertIsDisplayed()
    }

    @Test
    fun filteredEmptyStateOffersClearingTheFilters() {
        val repo = FakeMomentsRepository(
            initialPages = mapOf(null to (listOf(moment) to null)),
            profileId = me,
        )
        val vm = AlbumsViewModel(SavedStateHandle(), repo, families)
        vm.selectPoster("missing")

        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MaterialTheme {
                    AlbumsScreen(vm, onBack = {}, onOpenMoment = {})
                }
            }
        }
        val noMatches = context.getString(R.string.moments_no_matching)
        val clearFilters = context.getString(R.string.moments_clear_filters)
        compose.waitUntil(5_000) { compose.onNodeWithText(noMatches).isDisplayed() }

        compose.onNodeWithText(clearFilters).performClick()
        compose.waitUntil(5_000) { compose.onNodeWithText("+1").isDisplayed() }
    }
}
