package com.familyconnect.app.testing

import com.familyconnect.app.core.outbox.Outbox
import com.familyconnect.app.core.outbox.OutboxDao
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxFiles
import com.familyconnect.app.core.outbox.OutboxScheduler
import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.repository.chatrepository.ChatMessageHandler
import com.familyconnect.app.repository.chatrepository.ChatOutboxImpl
import com.familyconnect.app.repository.chatrepository.ChatRepository
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** `sync_outbox` in memory, with the same ordering as the Room queries. */
internal class InMemoryOutboxDao : OutboxDao {
    val rows = MutableStateFlow<Map<String, OutboxEntity>>(emptyMap())
    private val order = compareBy<OutboxEntity>({ it.createdAtMillis }, { it.key })

    override suspend fun insert(entry: OutboxEntity) = rows.update { if (entry.key in it) it else it + (entry.key to entry) }
    override suspend fun update(entry: OutboxEntity) = rows.update { if (entry.key in it) it + (entry.key to entry) else it }
    override suspend fun get(key: String) = rows.value[key]
    override suspend fun delete(key: String) = rows.update { it - key }
    override suspend fun due() = rows.value.values.filter { it.state.name in setOf("QUEUED", "SENDING") }.sortedWith(order)
    override fun observe(scope: String) = rows.map { all -> all.values.filter { it.scope == scope }.sortedWith(order) }
}

/** Runs a drain right away, as WorkManager would once online; counts the calls. */
internal class ImmediateScheduler : OutboxScheduler {
    var drain: () -> Unit = {}
    var scheduled = 0
    var cancelled = 0
    override fun schedule() { scheduled++; drain() }
    override fun cancel() { cancelled++ }
}

/** The real chat outbox (handler, payloads, files) over [InMemoryOutboxDao], draining on [dispatcher]. */
internal class TestChatOutbox(repository: ChatRepository, dir: File, dispatcher: CoroutineDispatcher) {
    val dao = InMemoryOutboxDao()
    val scheduler = ImmediateScheduler()
    val files = OutboxFiles(dir, dispatcher)
    val outbox = Outbox(dao, setOf(ChatMessageHandler(repository, files, NetworkModule.json())), scheduler, MutableClock())
    val chat = ChatOutboxImpl(outbox, files, NetworkModule.json())

    /** True while a temporary failure keeps rows queued; WorkManager would run [drainAgain] after a backoff. */
    var wantsRetry = false
        private set

    init {
        scheduler.drain = { CoroutineScope(dispatcher).launch { wantsRetry = outbox.drain() } }
    }

    fun drainAgain() = scheduler.drain()
}
