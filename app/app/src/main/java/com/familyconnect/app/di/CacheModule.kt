package com.familyconnect.app.di

import android.content.Context
import androidx.room.Room
import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.cache.RoomCachePurger
import com.familyconnect.app.core.arrived.ArrivedMessages
import com.familyconnect.app.core.arrived.OutboxArrivedMessages
import com.familyconnect.app.core.drafts.DraftDao
import com.familyconnect.app.core.drafts.DraftStore
import com.familyconnect.app.core.drafts.RoomDraftStore
import com.familyconnect.app.core.help.HelpMessages
import com.familyconnect.app.core.help.OutboxHelpMessages
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.MomentDelivery
import com.familyconnect.app.core.outbox.MomentOutbox
import com.familyconnect.app.core.outbox.OutboxDao
import com.familyconnect.app.core.outbox.OutboxScheduler
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.RoomMomentOutbox
import com.familyconnect.app.core.outbox.WorkManagerOutboxScheduler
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
    @Binds fun messageOutbox(implementation: RoomMessageOutbox): MessageOutbox
    @Binds fun momentOutbox(implementation: RoomMomentOutbox): MomentOutbox
    @Binds fun momentDelivery(implementation: RoomMomentOutbox): MomentDelivery
    @Binds fun arrivedMessages(implementation: OutboxArrivedMessages): ArrivedMessages
    @Binds fun helpMessages(implementation: OutboxHelpMessages): HelpMessages
    @Binds fun outboxScheduler(implementation: WorkManagerOutboxScheduler): OutboxScheduler
    @Binds fun draftStore(implementation: RoomDraftStore): DraftStore

    companion object {
        @Provides
        @Singleton
        fun database(@ApplicationContext context: Context): FamilyConnectDatabase =
            Room.databaseBuilder(context, FamilyConnectDatabase::class.java, FamilyConnectDatabase.NAME)
                .addMigrations(*FamilyConnectDatabase.MIGRATIONS)
                .build()

        @Provides
        fun cacheDao(database: FamilyConnectDatabase): CacheDao = database.cacheDao()

        @Provides
        fun outboxDao(database: FamilyConnectDatabase): OutboxDao = database.outboxDao()

        @Provides
        fun draftDao(database: FamilyConnectDatabase): DraftDao = database.draftDao()
    }
}
