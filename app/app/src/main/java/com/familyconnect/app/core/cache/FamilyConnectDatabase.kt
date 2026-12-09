package com.familyconnect.app.core.cache

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        CachedFamilyEntity::class,
        CachedFamilyMemberEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        CachedProfileEntity::class,
        CachedMomentEntity::class,
        SyncMetadataEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
internal abstract class FamilyConnectDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao

    companion object {
        const val NAME = "family_connect_cache.db"
    }
}
