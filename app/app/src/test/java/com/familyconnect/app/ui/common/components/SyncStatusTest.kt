package com.familyconnect.app.ui.common.components

import com.familyconnect.app.R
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
        assertEquals(R.string.common_sync_sending, SyncStatus.Sending.label)
        assertEquals(R.string.common_sync_waiting, SyncStatus.Waiting.label)
        assertEquals(R.string.common_sync_failed, SyncStatus.Failed.label)
    }
}
