package com.familyconnect.app.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import com.familyconnect.app.core.outbox.OutboxDao
import com.familyconnect.app.core.outbox.OutboxEntity

/**
 * The app's Room database: the offline cache (Section 7.3). The schema of every version is exported
 * to `app/schemas` and committed; a version bump adds a migration (auto or manual) and never edits a
 * shipped one. Tables hold family data only for the signed-in user and are purged on sign-out.
 */
@Database(
    version = 2,
    exportSchema = true,
    // 2: sync_outbox (W3-H1).
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    entities = [
        CachedProfileEntity::class,
        CachedFamilyEntity::class,
        CachedFamilyMemberEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        CachedNotificationEntity::class,
        SyncMetadataEntity::class,
        OutboxEntity::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
    abstract fun outboxDao(): OutboxDao

    companion object {
        const val NAME = "family-connect.db"
    }
}
