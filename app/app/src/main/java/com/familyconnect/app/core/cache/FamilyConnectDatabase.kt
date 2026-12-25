package com.familyconnect.app.core.cache

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.familyconnect.app.core.drafts.DraftDao
import com.familyconnect.app.core.drafts.MessageDraftEntity
import com.familyconnect.app.core.drafts.MomentDraftEntity
import com.familyconnect.app.ui.context.ContextOutboxDao
import com.familyconnect.app.core.outbox.OutboxDao
import com.familyconnect.app.core.outbox.OutboxEntity

@Database(
    entities = [
        CachedFamilyEntity::class,
        CachedFamilyMemberEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        CachedProfileEntity::class,
        CachedMomentEntity::class,
        SyncMetadataEntity::class,
        OutboxEntity::class,
        MomentDraftEntity::class,
        MessageDraftEntity::class,
    ],
    version = 9,
    exportSchema = false,
)
internal abstract class FamilyConnectDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
    abstract fun outboxDao(): OutboxDao
    abstract fun draftDao(): DraftDao
    abstract fun contextOutboxDao(): ContextOutboxDao

    companion object {
        const val NAME = "family_connect_cache.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS sync_outbox (idempotencyKey TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, familyId TEXT NOT NULL, targetId TEXT NOT NULL, payload TEXT NOT NULL, state TEXT NOT NULL, attemptCount INTEGER NOT NULL, lastError TEXT, createdAtEpochMs INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_familyId ON sync_outbox (familyId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_state ON sync_outbox (state)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_targetId ON sync_outbox (targetId)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN apiVersion TEXT NOT NULL DEFAULT 'v1'")
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN appVersion TEXT NOT NULL DEFAULT '0.1.0'")
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN sentMessageJson TEXT")
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN ownerUserId TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE sync_outbox SET ownerUserId = COALESCE((SELECT userId FROM cached_profile LIMIT 1), '')")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_messages ADD COLUMN locationJson TEXT")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS moment_drafts (id TEXT NOT NULL PRIMARY KEY, familyId TEXT, json TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_moment_drafts_familyId ON moment_drafts (familyId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS message_drafts (conversationId TEXT NOT NULL PRIMARY KEY, familyId TEXT NOT NULL, body TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_message_drafts_familyId ON message_drafts (familyId)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_family_members ADD COLUMN statusText TEXT")
                db.execSQL("ALTER TABLE cached_family_members ADD COLUMN statusEmoji TEXT")
                db.execSQL("ALTER TABLE cached_family_members ADD COLUMN statusExpiresAt TEXT")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_messages ADD COLUMN mediaId TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_family_members ADD COLUMN avatarVersion TEXT")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_conversations ADD COLUMN peerUserId TEXT")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
    }
}
