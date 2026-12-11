package com.familyconnect.app.core.cache

import android.database.SQLException
import com.familyconnect.app.core.drafts.momentDraftPhotoUris
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxScheduler
import com.familyconnect.app.core.outbox.momentPhotoUris
import com.familyconnect.app.core.session.SessionCachePurger
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.Lazy
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal interface CachePurger : SessionCachePurger {
    suspend fun purgeFamily(familyId: String, expectedEpoch: Long? = null)
}

@Singleton
internal class RoomCachePurger @Inject constructor(
    private val database: FamilyConnectDatabase,
    private val policy: CachePolicy,
    private val moments: Lazy<MomentsRepository>,
    private val outbox: OutboxScheduler,
    private val photos: CapturePhotoStore,
    private val json: Json,
) : CachePurger {
    override suspend fun purgeAll() {
        outbox.cancel()
        var queuedPhotos = emptyList<String>()
        try {
            policy.purge {
                withContext(Dispatchers.IO) {
                    queuedPhotos = database.outboxDao().payloads(OutboxEntity.KIND_MOMENT).flatMap(json::momentPhotoUris) +
                        database.draftDao().momentJsons().flatMap(json::momentDraftPhotoUris)
                    database.clearAllTables()
                }
            }
        } catch (error: SQLException) {
            throw IOException("Could not wipe the offline cache", error)
        }
        queuedPhotos.forEach(photos::delete)
        moments.get().clear()
    }

    override suspend fun purgeFamily(familyId: String, expectedEpoch: Long?) {
        var queuedPhotos = emptyList<String>()
        val purged = policy.purge(expectedEpoch) {
            queuedPhotos = database.outboxDao().payloads(OutboxEntity.KIND_MOMENT, familyId).flatMap(json::momentPhotoUris) +
                database.draftDao().momentJsons(familyId).flatMap(json::momentDraftPhotoUris)
            database.outboxDao().deleteFamily(familyId)
            database.draftDao().deleteFamilyMoments(familyId)
            database.draftDao().deleteFamilyMessages(familyId)
            database.cacheDao().purgeFamily(familyId)
        }
        if (!purged) return
        queuedPhotos.forEach(photos::delete)
        moments.get().clear()
    }
}
