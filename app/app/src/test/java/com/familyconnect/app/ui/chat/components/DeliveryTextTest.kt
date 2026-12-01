package com.familyconnect.app.ui.chat.components

import com.familyconnect.app.ui.chat.thread.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryTextTest {
    @Test fun storedMessagesHaveNoChip() {
        assertNull(DeliveryText.of(DeliveryStatus.Sent, null))
    }

    @Test fun pendingIsSending() {
        assertEquals(DeliveryText.PENDING, DeliveryText.of(DeliveryStatus.Pending, "NETWORK"))
    }

    @Test fun failedSaysWhyWhenTheUserCanActOnIt() {
        assertEquals("Not sent · the photo is no longer on this phone", DeliveryText.of(DeliveryStatus.Failed, "PHOTO_MISSING"))
        assertEquals("Not sent · you can no longer post here", DeliveryText.of(DeliveryStatus.Failed, "NOT_FOUND"))
        assertEquals("Not sent · you can no longer post here", DeliveryText.of(DeliveryStatus.Failed, "HTTP_403"))
        assertEquals("Not sent", DeliveryText.of(DeliveryStatus.Failed, "HTTP_503"))
        assertEquals("Not sent", DeliveryText.of(DeliveryStatus.Failed, null))
    }
}
