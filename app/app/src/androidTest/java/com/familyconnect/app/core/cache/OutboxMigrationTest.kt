package com.familyconnect.app.core.cache

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.core.outbox.OutboxState
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class OutboxMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun upgradingVersionTwoPreservesQueuedMessagesAndTheirOwner() = runBlocking {
        withOldDatabase(2) { name ->
            withDatabase(name) { database ->
                val item = database.outboxDao().find("synthetic-command")!!
                assertEquals("synthetic body", item.payload)
                assertEquals(OutboxState.QUEUED, item.state)
                assertEquals(3, item.attemptCount)
                assertEquals("synthetic-user", item.ownerUserId)
                assertEquals("v1", item.apiVersion)
                assertEquals("0.1.0", item.appVersion)
                assertEquals("synthetic-user", database.cacheDao().myUserId())
            }
        }
    }

    @Test
    fun upgradingVersionOnePreservesTheCacheAndCreatesTheOutbox() = runBlocking {
        withOldDatabase(1) { name ->
            withDatabase(name) { database ->
                assertEquals("synthetic-user", database.cacheDao().myUserId())
                assertEquals(0, database.outboxDao().unsettledCount())
                assertNotNull(database.outboxDao())
            }
        }
    }

    private fun open(name: String) = Room.databaseBuilder(context, FamilyConnectDatabase::class.java, name)
        .addMigrations(FamilyConnectDatabase.MIGRATION_1_2, FamilyConnectDatabase.MIGRATION_2_3, FamilyConnectDatabase.MIGRATION_3_4).build()

    private suspend fun <T> withDatabase(name: String, block: suspend (FamilyConnectDatabase) -> T): T {
        val database = open(name)
        return try {
            block(database)
        } finally {
            database.close()
        }
    }

    private suspend fun withOldDatabase(version: Int, verify: suspend (String) -> Unit) {
        val name = "outbox-migration-${UUID.randomUUID()}.db"
        try {
            withDatabase(name) { database ->
                val sql = database.openHelper.writableDatabase
                sql.execSQL("INSERT INTO cached_profile(userId) VALUES ('synthetic-user')")
                sql.execSQL("DROP TABLE sync_outbox")
                sql.execSQL("DROP TABLE room_master_table")
                sql.execSQL("DROP TABLE cached_messages")
                sql.execSQL("CREATE TABLE cached_messages (conversationId TEXT NOT NULL, clientMessageId TEXT NOT NULL, familyId TEXT NOT NULL, serverId TEXT NOT NULL, senderId TEXT NOT NULL, type TEXT NOT NULL, body TEXT, createdAt TEXT NOT NULL, PRIMARY KEY(conversationId, clientMessageId))")
                sql.execSQL("CREATE INDEX index_cached_messages_conversationId_createdAt ON cached_messages (conversationId, createdAt)")
                sql.execSQL("CREATE INDEX index_cached_messages_familyId ON cached_messages (familyId)")
                if (version == 2) {
                    FamilyConnectDatabase.MIGRATION_1_2.migrate(sql)
                    sql.execSQL("INSERT INTO sync_outbox VALUES ('synthetic-command', 'MESSAGE', 'synthetic-family', 'synthetic-chat', 'synthetic body', 'QUEUED', 3, 'Network', 1, 2)")
                }
                sql.version = version
            }
            verify(name)
        } finally {
            context.deleteDatabase(name)
        }
    }
}
