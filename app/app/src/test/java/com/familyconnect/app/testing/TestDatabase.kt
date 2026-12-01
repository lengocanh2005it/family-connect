package com.familyconnect.app.testing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.familyconnect.app.core.database.AppDatabase
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A fresh in-memory Room database (run the test with Robolectric). Close it after the test. */
internal fun inMemoryDatabase(): AppDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

/** A clock the test moves by hand. */
internal class MutableClock(var now: Instant = Instant.parse("2026-12-01T10:00:00Z")) : Clock() {
    override fun instant(): Instant = now
    override fun millis(): Long = now.toEpochMilli()
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): Clock = this
}
