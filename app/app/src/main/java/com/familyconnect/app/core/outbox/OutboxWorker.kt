package com.familyconnect.app.core.outbox

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider

/** Drains the outbox; asks WorkManager to back off and run again while something is left to retry. */
class OutboxWorker(
    context: Context,
    params: WorkerParameters,
    private val outbox: Outbox,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (outbox.drain()) Result.retry() else Result.success()
}

/** Builds [OutboxWorker] with its dependencies (the app's WorkManager configuration uses it). */
class OutboxWorkerFactory @Inject constructor(private val outbox: Provider<Outbox>) : WorkerFactory() {
    override fun createWorker(context: Context, workerClassName: String, params: WorkerParameters): ListenableWorker? =
        if (workerClassName == OutboxWorker::class.java.name) OutboxWorker(context, params, outbox.get()) else null
}

/**
 * One unique work chain. It runs only with a network connection, and a retry backs off exponentially
 * from [BACKOFF_SECONDS] (WorkManager caps it at 5 hours). Rows and work both survive process death.
 */
class WorkManagerOutboxScheduler(private val workManager: () -> WorkManager) : OutboxScheduler {
    override fun schedule() {
        // APPEND_OR_REPLACE: a command queued while a drain runs gets its own run after it.
        workManager().enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request())
    }

    override fun cancel() {
        workManager().cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "outbox"
        const val BACKOFF_SECONDS = 15L

        fun request(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
