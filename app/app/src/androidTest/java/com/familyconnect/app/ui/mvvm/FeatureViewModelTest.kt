package com.familyconnect.app.ui.mvvm

import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.RegisteredProfile
import com.familyconnect.app.repository.authrepository.AuthRepository
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.ui.auth.LoginViewModel
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.family.creategroup.CreateGroupViewModel
import com.familyconnect.app.ui.messages.MessagesViewModel
import com.familyconnect.app.ui.moments.capture.CaptureScreen
import com.familyconnect.app.ui.moments.capture.CaptureViewModel
import com.familyconnect.app.ui.moments.capture.decodeSelectedPhoto
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureViewModelTest {
    private val repository = object : AuthRepository {
        override suspend fun register(email: String, password: String, displayName: String): ApiResult<RegisteredProfile> = error("unused")
        override suspend fun signIn(email: String, password: String): ApiResult<Unit> = error("unused")
        override fun signOut() = Unit
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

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
                val decoded = decodeSelectedPhoto(context.contentResolver, Uri.fromFile(file))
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
            val decoded = decodeSelectedPhoto(context.contentResolver, Uri.fromFile(file))
            try {
                assertEquals(800, decoded.width)
                assertEquals(400, decoded.height)
                assertEquals(Color.GREEN, decoded.getPixel(100, 100))
            } finally { decoded.recycle() }
        } finally { source.recycle(); file.delete() }
    }

    @Test fun smallFormStateRestoresWithoutPersistingPasswordOrBitmap() {
        compose.runOnUiThread {
            val state = SavedStateHandle()
            val group = CreateGroupViewModel(state)
            group.updateName("a".repeat(80))
            group.updateDescription("b".repeat(250))
            group.toggleMember("an")
            val restored = CreateGroupViewModel(state)
            assertEquals(60, restored.name.value.length)
            assertEquals(200, restored.description.value.length)
            assertEquals(listOf("an"), restored.selected.value)
            val filters = SavedStateHandle()
            MessagesViewModel(filters).apply {
                selectGroups(false)
                updateQuery("LOREM IPSUM 03")
                assertEquals(listOf("contact-1"), conversations.map { it.id })
            }
            assertEquals("LOREM IPSUM 03", MessagesViewModel(filters).query.value)
            assertEquals("", MessagesViewModel(SavedStateHandle()).query.value)
            val loginState = SavedStateHandle()
            LoginViewModel(loginState, repository).apply {
                updateEmail("hello@example.com")
                updatePassword("secret")
            }
            val login = LoginViewModel(loginState, repository)
            assertEquals("hello@example.com", login.email.value)
            assertEquals("", login.password)
            assertFalse(loginState.contains("password"))
            val captureState = SavedStateHandle()
            CaptureViewModel(captureState).apply {
                updateCaption("Moment")
                capture(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
            }
            val capture = CaptureViewModel(captureState)
            assertEquals("Moment", capture.caption.value)
            assertNull(capture.capturedPhoto)
        }
    }

    @Test fun captureSystemBackDiscardsPhotoBeforeLeavingScreen() {
        val vm = CaptureViewModel(SavedStateHandle())
        val isOpen = mutableStateOf(true)
        compose.runOnUiThread {
            vm.capture(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
        }
        compose.setContent {
            FamilyConnectTheme {
                if (isOpen.value) CaptureScreen(vm, onBack = {
                    vm.discardPhoto()
                    isOpen.value = false
                })
                else Text("Camera closed")
            }
        }
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("Camera closed").assertIsDisplayed()
        compose.runOnIdle { assertNull(vm.capturedPhoto) }
    }
}
