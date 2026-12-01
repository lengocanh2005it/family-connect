package com.familyconnect.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The app's Room database: the offline cache (Section 7.3). The schema of every version is exported
 * to `app/schemas` and committed; a version bump adds a migration (auto or manual) and never edits a
 * shipped one. Tables hold family data only for the signed-in user and are purged on sign-out.
 */
@Database(
    version = 1,
    exportSchema = true,
    entities = [
        CachedProfileEntity::class,
        CachedFamilyEntity::class,
        CachedFamilyMemberEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        CachedNotificationEntity::class,
        SyncMetadataEntity::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao

    companion object {
        const val NAME = "family-connect.db"
    }
}
