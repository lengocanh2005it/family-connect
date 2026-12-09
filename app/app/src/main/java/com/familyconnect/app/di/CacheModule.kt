package com.familyconnect.app.di

import android.content.Context
import androidx.room.Room
import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.cache.RoomCachePurger
import com.familyconnect.app.core.session.SessionCachePurger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal interface CacheModule {
    @Binds fun cachePurger(implementation: RoomCachePurger): CachePurger
    @Binds fun sessionCachePurger(implementation: RoomCachePurger): SessionCachePurger

    companion object {
        @Provides
        @Singleton
        fun database(@ApplicationContext context: Context): FamilyConnectDatabase =
            Room.databaseBuilder(context, FamilyConnectDatabase::class.java, FamilyConnectDatabase.NAME)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        @Provides
        fun cacheDao(database: FamilyConnectDatabase): CacheDao = database.cacheDao()
    }
}
