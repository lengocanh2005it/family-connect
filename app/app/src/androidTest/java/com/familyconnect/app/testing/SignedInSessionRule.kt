package com.familyconnect.app.testing

import androidx.test.platform.app.InstrumentationRegistry
import com.familyconnect.app.core.session.tokenstore.AuthTokens
import com.familyconnect.app.core.session.tokenstore.TokenStoreImpl
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/** Seed local synthetic credentials before the activity starts; these tests do not call auth. */
class SignedInSessionRule : ExternalResource() {
    private val store by lazy {
        TokenStoreImpl(InstrumentationRegistry.getInstrumentation().targetContext)
    }

    override fun before() = runBlocking {
        store.write(AuthTokens("synthetic-access", "synthetic-refresh", System.currentTimeMillis() + 3_600_000))
    }

    override fun after() = runBlocking { store.clear() }
}
