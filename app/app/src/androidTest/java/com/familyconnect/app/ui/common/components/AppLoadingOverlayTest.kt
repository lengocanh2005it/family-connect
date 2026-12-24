package com.familyconnect.app.ui.common.components

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLoadingOverlayTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun overlayCoversWindowIncludingSystemBarsAndDisappearsWhenFinished() {
        val loading = mutableStateOf(true)
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.White))
            AppLoadingOverlay(loading.value)
        }
        val loadingDescription = compose.activity.getString(R.string.common_loading)
        val overlay = compose.onNodeWithContentDescription(loadingDescription)
        overlay.assertIsDisplayed()
        val actual = overlay.fetchSemanticsNode().boundsInWindow
        val expected = compose.activity.windowManager.currentWindowMetrics.bounds
        assertEquals(expected.width().toFloat(), actual.width, 1f)
        assertEquals(expected.height().toFloat(), actual.height, 1f)
        assertEquals(0f, actual.left, 1f)
        assertEquals(0f, actual.top, 1f)

        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            val x = expected.left + expected.width() / 3
            val reference = screenshot.getPixel(x, expected.top + expected.height() / 4)
            assertTrue("Scrim must dim the white background", android.graphics.Color.red(reference) in 180..230)
            for (y in listOf(expected.top + 2, expected.bottom - 2)) {
                val pixel = screenshot.getPixel(x, y)
                assertEquals("Red scrim at ($x,$y)", android.graphics.Color.red(reference), android.graphics.Color.red(pixel))
                assertEquals("Green scrim at ($x,$y)", android.graphics.Color.green(reference), android.graphics.Color.green(pixel))
                assertEquals("Blue scrim at ($x,$y)", android.graphics.Color.blue(reference), android.graphics.Color.blue(pixel))
            }
        } finally {
            screenshot.recycle()
        }
        compose.runOnUiThread { loading.value = false }
        compose.onNodeWithContentDescription(loadingDescription).assertDoesNotExist()
    }
}
