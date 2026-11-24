package com.familyconnect.app.auth

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.testing.nextTestText
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LoginViewModelTest {
    @Test
    fun emailEmitsRandomEditsButDoesNotRepeatIdenticalValues() = runTest {
        val vm = LoginViewModel(SavedStateHandle())
        val random = Random(1201)
        vm.email.test {
            assertEquals("", awaitItem())
            repeat(30) { index ->
                val email = "${random.nextTestText(20)}$index@example.com"
                vm.updateEmail(email)
                assertEquals(email, awaitItem())
                vm.updateEmail(email)
                expectNoEvents()
            }
            vm.updateEmail("")
            assertEquals("", awaitItem())
        }
    }

    @Test
    fun recreationRetainsEmailButNeverPersistsPassword() {
        val random = Random(1202)
        repeat(30) { index ->
            val state = SavedStateHandle()
            val vm = LoginViewModel(state)
            val email = "user$index@example.com"
            vm.updateEmail(email)
            vm.updatePassword(random.nextTestText(random.nextInt(1, 100)))

            val restored = LoginViewModel(state)
            assertEquals(email, restored.email.value)
            assertEquals("", restored.password)
            assertFalse(state.contains("password"))
            assertEquals(setOf("email"), state.keys())
        }
    }

    @Test
    fun clearingPasswordDoesNotChangeEmailOrOtherInstances() {
        val first = LoginViewModel(SavedStateHandle())
        val second = LoginViewModel(SavedStateHandle())
        first.updateEmail("lorem@example.com")
        first.updatePassword("Lorem ipsum")
        first.updatePassword("")

        assertEquals("", first.password)
        assertEquals("lorem@example.com", first.email.value)
        assertEquals("", second.email.value)
        assertEquals("", second.password)
    }
}
