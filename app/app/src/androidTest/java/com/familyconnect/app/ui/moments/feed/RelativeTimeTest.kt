package com.familyconnect.app.ui.moments.feed

import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.res.Configuration
import com.familyconnect.app.ui.moments.feed.components.relativeTime
import java.time.Instant
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.util.Locale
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

    @Test fun englishRelativeTimesMatchTheFeedWording() {
        val english = localizedContext(Locale.US)
        assertEquals("Just now", relativeTime(english, now.minusSeconds(59), now))
        assertEquals("1 minute ago", relativeTime(english, now.minusSeconds(60), now))
        assertEquals("5 minutes ago", relativeTime(english, now.minusSeconds(5 * 60L), now))
        assertEquals("3 hours ago", relativeTime(english, now.minusSeconds(3 * 60 * 60L), now))
        assertEquals("Yesterday", relativeTime(english, now.minusSeconds(24 * 60 * 60L), now))
        assertEquals("2 days ago", relativeTime(english, now.minusSeconds(2 * 24 * 60 * 60L), now))
        assertEquals("Dec 12, 2026", relativeTime(english, now.minusSeconds(10 * 24 * 60 * 60L), now))
    }

    @Test fun vietnameseMinutesUseTheReaderLanguage() {
        val vietnamese = localizedContext(Locale("vi"))
        assertEquals("Vừa xong", relativeTime(vietnamese, now, now))
        assertEquals("5 phút trước", relativeTime(vietnamese, now.minusSeconds(5 * 60L), now))
    }

    private fun localizedContext(locale: Locale) = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(locale) },
    )
}
