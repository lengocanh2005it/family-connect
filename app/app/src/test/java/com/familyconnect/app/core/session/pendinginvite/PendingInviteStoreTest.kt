package com.familyconnect.app.core.session.pendinginvite

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingInviteStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun saveOverwritesTakeConsumesOnceAndClearRemoves() = runTest {
        val file = File(folder.root, "pending_invite.preferences_pb")
        val job = Job()
        try {
            val store = PendingInviteStoreImpl(
                PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file },
            )
            assertNull(store.take())
            store.save("1111111111111111")
            store.save("2222222222222222")
            assertEquals("2222222222222222", store.token.first())
            assertEquals("2222222222222222", store.take())
            assertNull(store.take())
            store.save("3333333333333333")
            store.clear()
            assertNull(store.token.first())
        } finally {
            job.cancelAndJoin()
        }
    }
}
