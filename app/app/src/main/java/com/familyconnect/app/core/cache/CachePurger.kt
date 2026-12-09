package com.familyconnect.app.core.cache

import android.database.SQLException
import com.familyconnect.app.core.session.SessionCachePurger
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.Lazy
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface CachePurger : SessionCachePurger {
    suspend fun purgeFamily(familyId: String)
}

@Singleton
internal class RoomCachePurger @Inject constructor(
    private val database: FamilyConnectDatabase,
    private val policy: CachePolicy,
    private val moments: Lazy<MomentsRepository>,
) : CachePurger {
    override suspend fun purgeAll() {
        try {
            policy.purge { withContext(Dispatchers.IO) { database.clearAllTables() } }
        } catch (error: SQLException) {
            throw IOException("Could not wipe the offline cache", error)
        }
        moments.get().clear()
    }

    override suspend fun purgeFamily(familyId: String) {
        policy.purge { database.cacheDao().purgeFamily(familyId) }
        moments.get().clear()
    }
}
