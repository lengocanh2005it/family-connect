package com.familyconnect.app.common.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import com.familyconnect.app.MainActivity
import com.familyconnect.app.core.ui.FamilyConnectTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SharedComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun systemBarsUseDarkIconsForLightPalette() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertTrue(controller.isAppearanceLightStatusBars)
                assertTrue(controller.isAppearanceLightNavigationBars)
            }
        }
    }

    @Test
    fun textOnlyButtonBlocksLoadingClicksAndRecovers() {
        val isLoading = mutableStateOf(true)
        val enabled = mutableStateOf(true)
        var clicks = 0
        compose.setContent {
            FamilyConnectTheme {
                AppButton(
                    text = "Save",
                    onClick = { clicks++ },
                    style = AppButtonStyle.TextOnly,
                    enabled = enabled.value,
                    isLoading = isLoading.value,
                )
            }
        }
        val button = compose.onNodeWithText("Save")
        button.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(0, clicks)
            isLoading.value = false
        }
        button.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, clicks)
            enabled.value = false
        }
        button.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun allFieldsKeepAccessibleNamesAfterInput() {
        compose.setContent {
            var name by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var search by remember { mutableStateOf("") }
            FamilyConnectTheme {
                Column {
                    AppTextField(name, { name = it }, placeholder = "Name")
                    AppPasswordField(password, { password = it }, placeholder = "Password")
                    AppSearchField(search, { search = it }, placeholder = "Search")
                }
            }
        }
        for (label in listOf("Name", "Password", "Search")) {
            val field = compose.onNode(hasContentDescription(label) and hasSetTextAction())
            field.performTextInput("sample")
            field.assertExists()
        }
    }

    @Test
    fun passwordToggleNamesItsCurrentActionAndPreservesValue() {
        var password = "secret"
        compose.setContent {
            FamilyConnectTheme {
                AppPasswordField(password, { password = it }, placeholder = "Password")
            }
        }
        compose.onNodeWithContentDescription("Show password").performClick()
        compose.onNodeWithContentDescription("Hide password").assertExists().performClick()
        compose.onNodeWithContentDescription("Show password").assertExists()
        compose.runOnIdle { assertEquals("secret", password) }
    }
}
