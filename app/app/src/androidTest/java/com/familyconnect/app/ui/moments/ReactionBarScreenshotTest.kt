package com.familyconnect.app.ui.moments

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.FakeMomentsRepository
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.moments.feed.components.MomentCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Renders a feed card, taps each reaction in turn and saves a PNG of every state to
 * <app external files>/reaction-shots. Also checks that only one reaction is ever chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
class ReactionBarScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var repo: FakeMomentsRepository

    @Test fun eachReactionStateIsCapturedAndOnlyOneIsChosen() {
        val start = FakeMomentsRepository.sampleMoments().single().copy(
            reactions = ReactionSummary(
                ReactionType.entries.associateWith { 0 } + mapOf(ReactionType.LIKE to 3, ReactionType.LOVE to 5, ReactionType.WOW to 1),
                myReaction = null,
            ),
        )
        repo = FakeMomentsRepository(initialPages = mapOf(null to (listOf(start) to null)))
        runBlocking { repo.refresh(start.familyId) }

        compose.setContent {
            val moment by repo.moments.collectAsState()
            FamilyConnectTheme {
                // Inspection mode keeps the photo as a plain placeholder instead of loading media.
                // Ripples are off: a fading press ripple would linger in the captures.
                CompositionLocalProvider(LocalInspectionMode provides true, LocalRippleConfiguration provides null) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        AppHeader("Feed", onBack = {})
                        moment.firstOrNull()?.let { m ->
                            MomentCard(
                                moment = m,
                                onOpen = {},
                                onReaction = { type ->
                                    val target = if (m.reactions.myReaction == type) null else type
                                    runBlocking { repo.setReaction(m.id, target) }
                                },
                                onComments = {},
                                onPlace = {},
                            )
                        }
                    }
                }
            }
        }

        capture("01-no-reaction")
        ReactionType.entries.forEachIndexed { i, type ->
            tap(type)
            assertChosen(type)
            capture("%02d-%s-selected".format(i + 2, type.name.lowercase()))
        }
        tap(ReactionType.SAD)
        assertChosen(null)
        capture("07-sad-tapped-again-cleared")
    }

    private fun tap(type: ReactionType) {
        val name = type.name.lowercase().replaceFirstChar { it.uppercase() }
        compose.onNodeWithContentDescription(name, useUnmergedTree = true).performClick()
        // Let the press ripple fade out so the capture shows the settled state.
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    private fun assertChosen(expected: ReactionType?) {
        compose.runOnIdle {
            val reactions = repo.moments.value.single().reactions
            assertEquals(expected, reactions.myReaction)
            // Seed is LIKE 3, LOVE 5, WOW 1 (9) with nothing chosen: a single reaction adds exactly one.
            assertEquals(if (expected == null) 9 else 10, reactions.total)
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "reaction-shots")
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
