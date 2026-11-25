package com.familyconnect.app.mvvm

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.auth.LoginViewModel
import com.familyconnect.app.core.ui.FamilyConnectTheme
import com.familyconnect.app.family.creategroup.CreateGroupViewModel
import com.familyconnect.app.messages.MessagesViewModel
import com.familyconnect.app.moments.capture.CaptureScreen
import com.familyconnect.app.moments.capture.CaptureViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureViewModelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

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
            LoginViewModel(loginState).apply {
                updateEmail("hello@example.com")
                updatePassword("secret")
            }
            val login = LoginViewModel(loginState)
            assertEquals("hello@example.com", login.email.value)
            assertEquals("", login.password)
            assertFalse(loginState.contains("password"))
            val captureState = SavedStateHandle()
            CaptureViewModel(captureState).apply {
                updateCaption("Khoảnh khắc")
                capture(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
            }
            val capture = CaptureViewModel(captureState)
            assertEquals("Khoảnh khắc", capture.caption.value)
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
                else Text("Đã đóng camera")
            }
        }
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("Đã đóng camera").assertIsDisplayed()
        compose.runOnIdle { assertNull(vm.capturedPhoto) }
    }
}
