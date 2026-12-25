package com.familyconnect.app.core.cache

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.core.drafts.MessageDraftEntity
import com.familyconnect.app.core.drafts.MomentDraftEntity
import com.familyconnect.app.core.outbox.OutboxState
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.coroutines.flow.first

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
                assertEquals(CachedFamilyMemberEntity("synthetic-family", "synthetic-user", "Synthetic", "OWNER", 0), database.cacheDao().members("synthetic-family").single())
                val direct = CachedConversationEntity("synthetic-direct", "synthetic-family", "DIRECT", "2026-12-01T00:00:00Z", "synthetic-peer")
                database.cacheDao().saveDirectConversation(direct)
                database.cacheDao().saveDirectConversation(direct.copy(id = "synthetic-rejoined"))
                assertEquals("synthetic-rejoined", database.cacheDao().directConversation("synthetic-family", "synthetic-peer")!!.id)
                assertNull(database.cacheDao().conversation("synthetic-direct"))
                assertEquals("synthetic-chat", database.cacheDao().conversation("synthetic-family", "GROUP")!!.id)
                database.cacheDao().setAvatarVersion("synthetic-user", "version-1")
                assertEquals(listOf(MemberAvatar("synthetic-user", "version-1")), database.cacheDao().memberAvatars().first())
                assertEquals(0, database.outboxDao().unsettledCount())
                assertNotNull(database.outboxDao())
            }
        }
    }

    @Test
    fun upgradingVersionThreeKeepsTheOutboxAndCreatesTheDraftTables() = runBlocking {
        withOldDatabase(3) { name ->
            withDatabase(name) { database ->
                assertEquals("synthetic body", database.outboxDao().find("synthetic-command")!!.payload)
                val drafts = database.draftDao()
                drafts.upsertMessage(MessageDraftEntity("synthetic-chat", "synthetic-family", "half written", 1))
                drafts.upsertMoment(MomentDraftEntity("capture", "synthetic-family", "{}", 1))
                assertEquals("half written", drafts.message("synthetic-chat")!!.body)
                drafts.deleteFamilyMessages("synthetic-family")
                drafts.deleteFamilyMoments("synthetic-family")
                assertNull(drafts.message("synthetic-chat"))
                assertNull(drafts.moment("capture"))
            }
        }
    }

    private fun open(name: String) = Room.databaseBuilder(context, FamilyConnectDatabase::class.java, name)
        .addMigrations(*FamilyConnectDatabase.MIGRATIONS).build()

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
                sql.execSQL("DROP TABLE moment_drafts")
                sql.execSQL("DROP TABLE message_drafts")
                sql.execSQL("DROP TABLE room_master_table")
                sql.execSQL("DROP TABLE cached_family_members")
                sql.execSQL("CREATE TABLE cached_family_members (familyId TEXT NOT NULL, userId TEXT NOT NULL, displayName TEXT NOT NULL, role TEXT NOT NULL, sortOrder INTEGER NOT NULL, PRIMARY KEY(familyId, userId))")
                sql.execSQL("INSERT INTO cached_family_members VALUES ('synthetic-family', 'synthetic-user', 'Synthetic', 'OWNER', 0)")
                sql.execSQL("DROP TABLE cached_conversations")
                sql.execSQL("CREATE TABLE cached_conversations (id TEXT NOT NULL PRIMARY KEY, familyId TEXT NOT NULL, type TEXT NOT NULL, createdAt TEXT NOT NULL)")
                sql.execSQL("CREATE INDEX index_cached_conversations_familyId ON cached_conversations (familyId)")
                sql.execSQL("INSERT INTO cached_conversations VALUES ('synthetic-chat', 'synthetic-family', 'GROUP', '2026-12-01T00:00:00Z')")
                sql.execSQL("DROP TABLE cached_messages")
                sql.execSQL("CREATE TABLE cached_messages (conversationId TEXT NOT NULL, clientMessageId TEXT NOT NULL, familyId TEXT NOT NULL, serverId TEXT NOT NULL, senderId TEXT NOT NULL, type TEXT NOT NULL, body TEXT, createdAt TEXT NOT NULL, PRIMARY KEY(conversationId, clientMessageId))")
                sql.execSQL("CREATE INDEX index_cached_messages_conversationId_createdAt ON cached_messages (conversationId, createdAt)")
                sql.execSQL("CREATE INDEX index_cached_messages_familyId ON cached_messages (familyId)")
                if (version >= 2) {
                    FamilyConnectDatabase.MIGRATION_1_2.migrate(sql)
                    sql.execSQL("INSERT INTO sync_outbox VALUES ('synthetic-command', 'MESSAGE', 'synthetic-family', 'synthetic-chat', 'synthetic body', 'QUEUED', 3, 'Network', 1, 2)")
                }
                if (version >= 3) FamilyConnectDatabase.MIGRATION_2_3.migrate(sql)
                sql.version = version
            }
            verify(name)
        } finally {
            context.deleteDatabase(name)
        }
    }
}
