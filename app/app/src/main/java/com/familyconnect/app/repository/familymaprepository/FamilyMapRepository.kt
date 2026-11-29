package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.model.MemberPin

internal interface FamilyMapRepository {
    suspend fun loadMembers(): List<MemberPin>
}
