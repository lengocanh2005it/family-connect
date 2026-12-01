package com.familyconnect.app.core.outbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.familyconnect.app.testing.InMemoryOutboxDao
import com.familyconnect.app.testing.MutableClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OutboxWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dao = InMemoryOutboxDao()
    private var result: OutboxResult = OutboxResult.Sent
    private val handler = object : OutboxHandler {
        override val kind = "test"
        override suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit) = result
    }
    private val scheduler = WorkManagerOutboxScheduler { WorkManager.getInstance(context) }
    private val outbox = Outbox(dao, setOf(handler), scheduler, MutableClock())
    private val factory = OutboxWorkerFactory { outbox }

    @Before fun initWorkManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(factory).setExecutor(SynchronousExecutor()).build(),
        )
    }

    private fun work() = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WorkManagerOutboxScheduler.WORK_NAME).get()

    @Test fun queuedWorkWaitsForTheNetworkThenSendsOnce() = runBlocking {
        outbox.enqueue("test", "k1", "scope", "{}")
        val info = work().single()
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(1, dao.rows.value.size)

        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(info.id)

        assertEquals(WorkInfo.State.SUCCEEDED, work().single().state)
        assertEquals(0, dao.rows.value.size)
    }

    @Test fun retriesAreExponential() {
        val request = WorkManagerOutboxScheduler.request()
        assertEquals(BackoffPolicy.EXPONENTIAL, request.workSpec.backoffPolicy)
        assertEquals(WorkManagerOutboxScheduler.BACKOFF_SECONDS * 1000, request.workSpec.backoffDelayDuration)
    }

    @Test fun theWorkerAsksForARetryWhileARowIsStillQueued() = runBlocking {
        dao.insert(OutboxEntity("k1", "test", "scope", "{}", OutboxState.QUEUED, 0, null, 0))
        result = OutboxResult.Retry("NETWORK")
        val worker = TestListenableWorkerBuilder<OutboxWorker>(context).setWorkerFactory(factory).build()
        assertEquals(ListenableWorker.Result.retry(), worker.doWork())

        result = OutboxResult.Sent
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }

    @Test fun cancelStopsTheQueuedWork() = runBlocking {
        outbox.enqueue("test", "k1", "scope", "{}")
        scheduler.cancel()
        assertEquals(WorkInfo.State.CANCELLED, work().single().state)
    }
}
