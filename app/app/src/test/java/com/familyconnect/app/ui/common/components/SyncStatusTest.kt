package com.familyconnect.app.ui.common.components

import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncStatusTest {
    @Test fun chatMessagesMapToPendingAndFailedChips() {
        assertEquals(SyncStatus.Sending, MessageStatus.PENDING.syncStatus())
        assertEquals(SyncStatus.Waiting, MessageStatus.QUEUED.syncStatus())
        assertEquals(SyncStatus.Failed, MessageStatus.FAILED.syncStatus())
        assertNull(MessageStatus.SENT.syncStatus())
    }

    @Test fun outboxItemsMapToPendingAndFailedChips() {
        assertEquals(SyncStatus.Waiting, OutboxState.QUEUED.syncStatus())
        assertEquals(SyncStatus.Sending, OutboxState.SENDING.syncStatus())
        assertEquals(SyncStatus.Failed, OutboxState.FAILED.syncStatus())
        assertNull(OutboxState.SENT.syncStatus())
    }

    @Test fun labelsNeverClaimSuccess() {
        assertEquals("Sending…", SyncStatus.Sending.label)
        assertEquals("Waiting to send", SyncStatus.Waiting.label)
        assertEquals("Not sent", SyncStatus.Failed.label)
    }
}
