package com.familyconnect.app.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.familyconnect.app.core.database.AppDatabase
import com.familyconnect.app.core.database.CacheDao
import com.familyconnect.app.core.database.CachePurge
import com.familyconnect.app.core.drafts.DraftDao
import com.familyconnect.app.core.outbox.OutboxDao
import com.familyconnect.app.core.outbox.OutboxFiles
import com.familyconnect.app.core.outbox.OutboxScheduler
import com.familyconnect.app.core.outbox.WorkManagerOutboxScheduler
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()

    @Provides
    fun cacheDao(database: AppDatabase): CacheDao = database.cacheDao()

    @Provides
    fun outboxDao(database: AppDatabase): OutboxDao = database.outboxDao()

    @Provides
    fun draftDao(database: AppDatabase): DraftDao = database.draftDao()

    @Provides
    @Singleton
    fun outboxScheduler(@ApplicationContext context: Context): OutboxScheduler =
        WorkManagerOutboxScheduler { WorkManager.getInstance(context) }

    @Provides
    @Singleton
    fun outboxFiles(@ApplicationContext context: Context) = OutboxFiles(File(context.filesDir, "outbox"))

    /** Sign-out stops the outbox first, so nothing queued by this user is sent after it (F21). */
    @Provides
    @Singleton
    fun cachePurge(
        database: AppDatabase,
        scheduler: OutboxScheduler,
        files: OutboxFiles,
        session: AuthSession,
        @SessionScope scope: CoroutineScope,
    ): CachePurge = CachePurge(
        signedOut = session.state.map { it == SessionState.SignedOut },
        purge = {
            scheduler.cancel()
            withContext(Dispatchers.IO) {
                database.clearAllTables()
                files.clear()
            }
        },
        scope = scope,
    )
}
