package com.familyconnect.app.core.cache

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The SQL of the two Arrived rows (F26), which the in-memory fake of the unit tests cannot prove. */
@RunWith(AndroidJUnit4::class)
class ArrivedOutboxStorageTest {
    @Test
    fun aSentCheckInIsKeptWhileItsMessageIsNotSentAndTheChatShowsOnlyTheMessage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FamilyConnectDatabase::class.java).build()
        try {
            val dao = db.outboxDao()
            val checkIn = OutboxEntity(
                "check-in", OutboxEntity.KIND_CHECKIN, "family", "message", "{}", OutboxState.SENT, 1, null, 1, 1,
            )
            val message = checkIn.copy(
                idempotencyKey = "message", kind = OutboxEntity.KIND_ARRIVED, targetId = "conversation",
                state = OutboxState.FAILED,
            )
            dao.insertAll(listOf(checkIn, message))

            assertEquals(listOf(checkIn, message), dao.arrivals("family").first())
            assertEquals(listOf(message), dao.messages("conversation").first())

            dao.deleteConversation("family", "conversation")
            dao.deleteSentBefore(2)
            assertEquals(listOf(checkIn, message), dao.arrivals("family").first())

            dao.delete("message")
            dao.deleteSentBefore(2)
            assertEquals(emptyList<OutboxEntity>(), dao.arrivals("family").first())
        } finally {
            db.close()
        }
    }
}
