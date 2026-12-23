package com.familyconnect.app.ui.moments.feed

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyconnect.app.ui.moments.feed.components.relativeTime
import java.time.Instant
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RelativeTimeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.parse("2026-12-22T10:00:00Z")

    @Test fun aTimeAheadOfThePhoneClockReadsAsNow() {
        assertEquals(relativeTime(context, now, now), relativeTime(context, now.plusSeconds(5), now))
        assertEquals(relativeTime(context, now, now), relativeTime(context, now.plusSeconds(300), now))
    }

    @Test fun aPastTimeIsUnchanged() {
        assertNotEquals(relativeTime(context, now, now), relativeTime(context, now.minusSeconds(300), now))
    }
}
