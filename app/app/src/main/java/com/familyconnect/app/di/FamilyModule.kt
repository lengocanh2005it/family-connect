package com.familyconnect.app.di

import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.MemberStatusRepository
import com.familyconnect.app.api.family.RetrofitFamilyInviteRepository
import com.familyconnect.app.api.family.RetrofitFamilyRepository
import com.familyconnect.app.api.family.RetrofitMemberStatusRepository
import com.familyconnect.app.ui.family.FamilyActionStore
import com.familyconnect.app.ui.family.LocalFamilyActionStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface FamilyModule {
    @Binds fun familyRepository(implementation: RetrofitFamilyRepository): FamilyRepository
    @Binds fun invites(implementation: RetrofitFamilyInviteRepository): FamilyInviteRepository
    @Binds fun memberStatus(implementation: RetrofitMemberStatusRepository): MemberStatusRepository
    @Binds fun familyActions(implementation: LocalFamilyActionStore): FamilyActionStore
}
