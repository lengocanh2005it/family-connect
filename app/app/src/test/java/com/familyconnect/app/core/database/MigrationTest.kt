package com.familyconnect.app.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every shipped schema version must open as the current one without losing cached rows. The old
 * database is built from its exported schema (`app/schemas`), then Room migrates it on open and
 * validates the result against the current entities.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Creates [name] exactly as schema [version] of [AppDatabase] did. */
    private fun createFromSchema(name: String, version: Int): SQLiteDatabase {
        val dir = File(checkNotNull(System.getProperty("room.schemas.dir")), AppDatabase::class.java.name)
        val database = Json.parseToJsonElement(File(dir, "$version.json").readText()).jsonObject.getValue("database").jsonObject
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs(); delete() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        database.getValue("entities").jsonArray.forEach { entity ->
            val table = entity.jsonObject.getValue("tableName").jsonPrimitive.content
            val statements = listOf(entity.jsonObject.getValue("createSql")) +
                entity.jsonObject["indices"]?.jsonArray.orEmpty().map { it.jsonObject.getValue("createSql") }
            statements.forEach { db.execSQL(it.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
        }
        database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
        db.version = database.getValue("version").jsonPrimitive.int
        return db
    }

    @Test fun version1OpensAsTheCurrentVersionWithItsCacheAndAnEmptyOutbox() = runBlocking {
        createFromSchema(DB, 1).use { db ->
            db.execSQL("INSERT INTO sync_metadata (stream, cursor, fetchedAtMillis) VALUES ('messages:c1', 'cursor-1', 1)")
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, DB).build()
        try {
            assertEquals("cursor-1", room.cacheDao().sync(SyncStreams.messages("c1"))?.cursor)
            assertEquals(emptyList<Any>(), room.outboxDao().due())
            assertEquals(CURRENT, room.openHelper.readableDatabase.version)
        } finally {
            room.close()
        }
    }

    @Test fun version2OpensAsTheCurrentVersionWithItsOutboxAndNoDrafts() = runBlocking {
        createFromSchema(DB, 2).use { db ->
            db.execSQL("INSERT INTO sync_metadata (stream, cursor, fetchedAtMillis) VALUES ('messages:c1', 'cursor-2', 1)")
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, DB).build()
        try {
            assertEquals("cursor-2", room.cacheDao().sync(SyncStreams.messages("c1"))?.cursor)
            assertEquals(null, room.draftDao().text("message:c1"))
            assertEquals(CURRENT, room.openHelper.readableDatabase.version)
        } finally {
            room.close()
        }
    }

    @Test fun version3OpensAsTheCurrentVersionWithItsDraftsAndNoCachedMoments() = runBlocking {
        createFromSchema(DB, 3).use { db ->
            db.execSQL("INSERT INTO drafts (`key`, text, updatedAtMillis) VALUES ('moment', 'Picnic', 1)")
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, DB).build()
        try {
            assertEquals("Picnic", room.draftDao().text("moment"))
            assertEquals(emptyList<Any>(), room.cacheDao().feed("f1"))
            assertEquals(CURRENT, room.openHelper.readableDatabase.version)
        } finally {
            room.close()
        }
    }

    private companion object {
        const val DB = "migration-test.db"
        const val CURRENT = 4
    }
}
