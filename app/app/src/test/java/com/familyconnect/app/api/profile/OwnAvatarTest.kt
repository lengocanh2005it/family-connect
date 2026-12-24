package com.familyconnect.app.api.profile

import com.familyconnect.app.core.cache.MemberAvatar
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
        assertEquals(MemberAvatar("me", "v1"), own.current.value)

        answer = { OwnProfileDto("me") }
        own.refresh()
        assertNull(own.current.value)
    }

    @Test fun aFailedRefreshKeepsThePicture() = runTest {
        own.refresh()
        answer = { throw IOException() }
        own.refresh()
        assertEquals(MemberAvatar("me", "v1"), own.current.value)
    }

    @Test fun aSlowRefreshDoesNotReplaceAPictureSavedMeanwhile() = runTest {
        answer = { own.set("me", "v2"); OwnProfileDto("me", avatarVersion = "v1") }
        own.refresh()
        assertEquals(MemberAvatar("me", "v2"), own.current.value)
    }
}
