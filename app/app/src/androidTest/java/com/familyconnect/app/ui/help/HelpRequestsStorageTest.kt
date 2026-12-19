package com.familyconnect.app.ui.help

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxState
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HelpRequestsStorageTest {
    @Test fun failedHelpWithoutAKnownChatSurvivesReopenAndTheQueryExcludesOtherFamiliesAndKinds() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "help-test-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, FamilyConnectDatabase::class.java, name).build()
        val help = OutboxEntity("help", OutboxEntity.KIND_HELP, "family", "", """{"body":"Please call me"}""",
            OutboxState.FAILED, 8, "Retry stopped", 1, 2, ownerUserId = "synthetic-user")
        try {
            val db = open()
            try {
                db.outboxDao().insert(help)
                db.outboxDao().insert(help.copy(idempotencyKey = "other-family", familyId = "elsewhere"))
                db.outboxDao().insert(help.copy(idempotencyKey = "ordinary-chat", kind = OutboxEntity.KIND_MESSAGE))
            } finally {
                db.close()
            }
            val reopened = open()
            try {
                assertEquals(listOf(help), reopened.outboxDao().helpMessages("family").first())
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
