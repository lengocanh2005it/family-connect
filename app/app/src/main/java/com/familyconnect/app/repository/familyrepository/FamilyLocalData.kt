package com.familyconnect.app.repository.familyrepository

/**
 * Something this device keeps for one family (the saved location share, a chat cache) that must be
 * dropped once the user leaves that family or is removed from it (F02, SEC-09).
 *
 * Each feature that stores per-family data adds its own implementation with `@Binds @IntoSet`
 * in a `SingletonComponent` module. The set is empty until one does.
 */
internal fun interface FamilyLocalData {
    suspend fun clear(familyId: String)
}
