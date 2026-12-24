package com.familyconnect.app.ui.home.familymap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.DisplayMetrics
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoPinImageTest {
    @Test fun thePhotoFillsTheHoleAndLeavesThePinAsItWas() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photo = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
            for (x in 256 until 512) for (y in 0 until 512) setPixel(x, y, Color.BLUE)
        }
        for (isMe in listOf(false, true)) {
            val plain = pinImage(context, isMe)
            val pin = photoPinImage(context, isMe, photo)

            assertEquals(Color.GREEN, pin.getPixel(40, 104))
            assertEquals(Color.BLUE, pin.getPixel(168, 104))
            for ((x, y) in listOf(0 to 0, 24 to 104, 104 to 30, 104 to 220)) {
                assertEquals("at $x,$y", plain.getPixel(x, y), pin.getPixel(x, y))
            }
            assertEquals(DisplayMetrics.DENSITY_XXXHIGH, pin.density)
        }
    }
}
