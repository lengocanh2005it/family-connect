package com.familyconnect.app.di

import android.content.Context
import androidx.room.Room
import com.familyconnect.app.core.database.AppDatabase
import com.familyconnect.app.core.database.CacheDao
import com.familyconnect.app.core.database.CachePurge
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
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
    @Singleton
    fun cachePurge(database: AppDatabase, session: AuthSession, @SessionScope scope: CoroutineScope): CachePurge =
        CachePurge(
            signedOut = session.state.map { it == SessionState.SignedOut },
            purge = { withContext(Dispatchers.IO) { database.clearAllTables() } },
            scope = scope,
        )
}
