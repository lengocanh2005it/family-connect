package com.familyconnect.app.ui.mvvm

import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.media.decodeOrientedPhoto
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.RegisteredProfile
import com.familyconnect.app.repository.authrepository.AuthRepository
import com.familyconnect.app.ui.auth.LoginViewModel
import com.familyconnect.app.ui.messages.MessagesViewModel
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureViewModelTest {
    private val noFamilies = object : FamilyRepository {
        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> = ApiResult.Success(emptyList())
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }
    /** Never reached: without a Family the Messages sheet asks nobody who the caller is. */
    private val noChat = object : ChatRepository {
        override suspend fun myUserId(): ApiResult<String> = error("unused")
        override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> = error("unused")
        override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean): ApiResult<DirectConversationDto> = error("unused")
        override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> = error("unused")
        override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> = error("unused")
        override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> = error("unused")
        override suspend fun sendPhoto(
            conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
        ): ApiResult<MessageDto> = error("unused")

        override suspend fun sendHelp(
            conversationId: String, clientMessageId: String, body: String,
            location: com.familyconnect.app.api.chat.LocationSnapshotDto?, session: AccessToken?,
        ): ApiResult<MessageDto> = error("unused")
        override suspend fun markRead(conversationId: String): ApiResult<Unit> = error("unused")
    }
    private val repository = object : AuthRepository {
        override suspend fun register(email: String, password: String, displayName: String): ApiResult<RegisteredProfile> = error("unused")
        override suspend fun signIn(email: String, password: String): ApiResult<Unit> = error("unused")
        override fun signOut() = Unit
    }

    @Test fun selectedPhotoDecodingRespectsEveryExifOrientation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        for (y in 0 until source.height) for (x in 0 until source.width) {
            source.setPixel(x, y, colors[(if (y < 40) 0 else 2) + (if (x < 60) 0 else 1)])
        }
        val expectedCorners = listOf(
            listOf(0, 1, 2, 3), listOf(1, 0, 3, 2), listOf(3, 2, 1, 0), listOf(2, 3, 0, 1),
            listOf(0, 2, 1, 3), listOf(2, 0, 3, 1), listOf(3, 1, 2, 0), listOf(1, 3, 0, 2),
        )
        val file = File.createTempFile("exif-orientation-", ".jpg", context.cacheDir)
        try {
            for (orientation in 1..8) {
                file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 100, it)) }
                ExifInterface(file.path).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                    saveAttributes()
                }
                val decoded = decodeOrientedPhoto(context.contentResolver, Uri.fromFile(file))
                try {
                    assertEquals(if (orientation >= 5) 80 else 120, decoded.width)
                    assertEquals(if (orientation >= 5) 120 else 80, decoded.height)
                    val points = listOf(1 to 1, 3 to 1, 1 to 3, 3 to 3)
                    points.forEachIndexed { index, (x, y) ->
                        val actual = decoded.getPixel(decoded.width * x / 4, decoded.height * y / 4)
                        val expected = colors[expectedCorners[orientation - 1][index]]
                        for (shift in listOf(0, 8, 16)) {
                            assertTrue("orientation=$orientation corner=$index", kotlin.math.abs(
                                ((actual shr shift) and 255) - ((expected shr shift) and 255),
                            ) < 12)
                        }
                    }
                } finally { decoded.recycle() }
            }
        } finally { source.recycle(); file.delete() }
    }

    @Test fun selectedPhotoWithoutExifStillDecodesAndIsDownsampled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("photo-without-exif-", ".png", context.cacheDir)
        val source = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        try {
            file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val decoded = decodeOrientedPhoto(context.contentResolver, Uri.fromFile(file), maxEdge = 800)
            try {
                assertEquals(800, decoded.width)
                assertEquals(400, decoded.height)
                assertEquals(Color.GREEN, decoded.getPixel(100, 100))
            } finally { decoded.recycle() }
        } finally { source.recycle(); file.delete() }
    }

    @Test fun smallFormStateRestoresWithoutPersistingPassword() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val filters = SavedStateHandle()
            MessagesViewModel(filters, noFamilies, noChat).updateQuery("LOREM IPSUM 03")
            assertEquals("LOREM IPSUM 03", MessagesViewModel(filters, noFamilies, noChat).query.value)
            assertEquals("", MessagesViewModel(SavedStateHandle(), noFamilies, noChat).query.value)
            val loginState = SavedStateHandle()
            LoginViewModel(loginState, repository).apply {
                updateEmail("hello@example.com")
                updatePassword("secret")
            }
            val login = LoginViewModel(loginState, repository)
            assertEquals("hello@example.com", login.email.value)
            assertEquals("", login.password)
            assertFalse(loginState.contains("password"))
        }
    }
}
