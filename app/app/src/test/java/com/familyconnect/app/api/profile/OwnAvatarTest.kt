package com.familyconnect.app.api.profile

import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response

class OwnAvatarTest {
    private var answer: () -> OwnProfileDto = { OwnProfileDto("me", avatarVersion = "v1") }
    private val own = OwnAvatar(
        object : ProfileService { override suspend fun me() = Response.success(answer()) },
        Json,
    )

    @Test fun thePictureIsKnownWithoutAFamily() = runTest {
        own.refresh()
        assertEquals(mapOf("me" to "v1"), emptyMap<String, String>().withOwnPicture(own.current.value, "me"))
    }

    @Test fun aRefreshReplacesTheCachedMemberPicture() = runTest {
        val cached = mapOf("me" to "old", "other" to "v9")
        own.refresh()
        assertEquals(mapOf("me" to "v1", "other" to "v9"), cached.withOwnPicture(own.current.value, "me"))

        answer = { OwnProfileDto("me") }
        own.refresh()
        assertEquals(mapOf("other" to "v9"), cached.withOwnPicture(own.current.value, "me"))
    }

    @Test fun thePictureOfAnEarlierSessionIsNotUsed() = runTest {
        own.refresh()
        assertEquals(emptyMap<String, String>(), emptyMap<String, String>().withOwnPicture(own.current.value, "someone-else"))
    }

    @Test fun aFailedRefreshKeepsThePicture() = runTest {
        own.refresh()
        answer = { throw IOException() }
        own.refresh()
        assertEquals("v1", own.current.value?.version)
    }

    @Test fun aSlowRefreshDoesNotReplaceAPictureSavedMeanwhile() = runTest {
        answer = { own.set("me", "v2"); OwnProfileDto("me", avatarVersion = "v1") }
        own.refresh()
        assertEquals("v2", own.current.value?.version)
    }

    @Test fun aSlowFirstRefreshDoesNotBringBackARemovedPicture() = runTest {
        answer = { own.set("me", null); OwnProfileDto("me", avatarVersion = "v1") }
        own.refresh()
        assertNull(own.current.value?.version)
    }
}
