package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.ui.messages.MessagesViewModel
import com.familyconnect.app.testing.nextTestText
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewModelTest {
    @Test
    fun everyListedConversationOpensWithMessagesScopedToItsId() {
        val list = MessagesViewModel(SavedStateHandle())
        val groups = list.conversations
        list.selectGroups(false)
        val conversations = (groups + list.conversations).shuffled(Random(1205))
        assertTrue(conversations.isNotEmpty())
        for (conversation in conversations) {
            val vm = ChatViewModel(SavedStateHandle(mapOf("conversationId" to conversation.id)))
            assertEquals(conversation.id, vm.conversation?.id)
            assertEquals(conversation.name, vm.conversation?.name)
            assertEquals(conversation.isGroup, vm.conversation?.isGroup)
            assertTrue(vm.messages.isNotEmpty())
            assertTrue(vm.messages.all { it.conversationId == conversation.id && it.text.isNotBlank() })
        }
    }

    @Test
    fun missingOrRandomUnknownConversationHasNoMessages() {
        val missing = ChatViewModel(SavedStateHandle())
        assertNull(missing.conversation)
        assertTrue(missing.messages.isEmpty())
        val random = Random(1206)
        for (id in listOf("") + List(30) { "unknown-$it-${random.nextTestText(20)}" }) {
            val vm = ChatViewModel(SavedStateHandle(mapOf("conversationId" to id)))
            assertNull("id=$id", vm.conversation)
            assertTrue(vm.messages.isEmpty())
        }
    }

    @Test
    fun randomDraftEditsRemainLocalAndRestoreWithoutChangingMessages() = runTest {
        val state = SavedStateHandle(mapOf("conversationId" to "friends"))
        val first = ChatViewModel(state)
        val second = ChatViewModel(SavedStateHandle(mapOf("conversationId" to "project")))
        val originalMessages = first.messages.toList()
        val random = Random(1207)
        first.draft.test {
            assertEquals("", awaitItem())
            repeat(30) { index ->
                val text = "$index ${random.nextTestText(random.nextInt(1, 300))}"
                first.updateDraft(text)
                assertEquals(text, awaitItem())
                assertEquals(text, ChatViewModel(state).draft.value)
                assertEquals("", second.draft.value)
                assertEquals(originalMessages, first.messages)
            }
            first.updateDraft("")
            assertEquals("", awaitItem())
        }
    }
}
