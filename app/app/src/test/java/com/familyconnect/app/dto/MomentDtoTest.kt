package com.familyconnect.app.dto

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The moments DTOs against sample responses of #176–#178 and the request bodies they validate. */
class MomentDtoTest {
    private val json = Fixtures.json

    @Test fun `a created moment decodes with its place and photos in order`() {
        val moment = Fixtures.decode("moment-create", MomentResponse.serializer())
        assertEquals(MomentPlaceDto("Da Lat", 11.94, 108.44), moment.place)
        assertEquals(2, moment.mediaIds.size)
    }

    @Test fun `a feed page decodes null caption, place without a point, no place and the cursor`() {
        val page = Fixtures.decode("moments-feed", MomentFeedPage.serializer())
        assertNull(page.items[0].caption)
        assertEquals(MomentPlaceDto("Home", null, null), page.items[0].place)
        assertNull(page.items[1].place)
        assertEquals("eyJ0IjoiMjAyNi0xMS0zMFQxNzozMDowMC4wMDBaIiwiaWQiOiI3YTJkIn0", page.nextCursor)
        assertEquals(ReactionSummary(ReactionCounts(0, 2, 1, 0, 0), ReactionType.LOVE), page.items[0].reactions)
        assertNull(page.items[1].reactions.myReaction)
    }

    @Test fun `a reaction request sends the type as its contract name`() {
        assertEquals("""{"type":"HAHA"}""", json.encodeToString(SetReactionRequest.serializer(), SetReactionRequest(ReactionType.HAHA)))
    }

    @Test fun `toggling adds, changes and removes one reaction`() {
        val added = ReactionSummary.NONE.toggled(ReactionType.LOVE)
        assertEquals(ReactionSummary(ReactionCounts(0, 1, 0, 0, 0), ReactionType.LOVE), added)
        val changed = added.toggled(ReactionType.WOW)
        assertEquals(ReactionSummary(ReactionCounts(0, 0, 0, 1, 0), ReactionType.WOW), changed)
        assertEquals(ReactionSummary.NONE, changed.toggled(ReactionType.WOW))
    }

    @Test fun `a comment page decodes, last page has a null cursor`() {
        val page = Fixtures.decode("moment-comments-page", CommentPage.serializer())
        assertEquals("Lovely!", page.items.single().body)
        assertNull(page.nextCursor)
    }

    @Test fun `create request leaves out an absent caption and place and never sends momentAt`() {
        val body = json.encodeToJsonElement(CreateMomentRequest.serializer(), CreateMomentRequest("r1", listOf("p1"))).jsonObject
        assertEquals(setOf("requestId", "mediaIds"), body.keys)
    }

    @Test fun `a typed place is sent with null coordinates, as the contract allows`() {
        val request = CreateMomentRequest("r1", listOf("p1"), "Hi", MomentPlaceDto("Da Lat", null, null))
        assertEquals(
            """{"requestId":"r1","mediaIds":["p1"],"caption":"Hi","place":{"label":"Da Lat","lat":null,"lon":null}}""",
            json.encodeToString(CreateMomentRequest.serializer(), request),
        )
    }

    @Test fun `comment requests carry only the contract fields`() {
        assertEquals("""{"requestId":"r1","body":"Hi"}""", json.encodeToString(CreateCommentRequest.serializer(), CreateCommentRequest("r1", "Hi")))
        assertEquals("""{"body":"Hi"}""", json.encodeToString(UpdateCommentRequest.serializer(), UpdateCommentRequest("Hi")))
    }
}
