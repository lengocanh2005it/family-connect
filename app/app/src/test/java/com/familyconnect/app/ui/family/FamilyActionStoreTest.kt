package com.familyconnect.app.ui.family

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FamilyActionStoreTest {
    @Test fun pendingCommandCanBeReadByANewStoreAndIsScopedToProfileAndFamily() = runTest {
        val data = object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                data.value = transform(data.value)
                return data.value
            }
        }
        val first = LocalFamilyActionStore(data, { "profile-a" }, Json)
        val pending = PendingFamilyAction(PendingFamilyActionKind.LEAVE, "request-id", "new-owner")
        first.write("profile-a", "family", pending)

        val reopened = LocalFamilyActionStore(data, { "profile-a" }, Json)
        assertEquals(pending, reopened.read("profile-a", "family"))
        assertNull(reopened.read("profile-b", "family"))
        assertNull(reopened.read("profile-a", "other-family"))
        reopened.write("profile-a", "family", null)
        assertNull(first.read("profile-a", "family"))
    }
}
