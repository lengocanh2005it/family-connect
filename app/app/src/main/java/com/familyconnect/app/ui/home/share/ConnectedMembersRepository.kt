package com.familyconnect.app.ui.home.share

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Qualifier

internal interface ConnectedMembersRepository {
    suspend fun connectedMembers(): List<ShareMember>
}

internal class FakeConnectedMembersRepository @Inject constructor() : ConnectedMembersRepository {
    override suspend fun connectedMembers(): List<ShareMember> = listOf(
        ShareMember(id = "member-1", name = "Mom"),
        ShareMember(id = "member-2", name = "Dad"),
        ShareMember(id = "member-3", name = "Emily Johnson"),
        ShareMember(id = "member-4", name = "Grandma"),
        ShareMember(id = "member-5", name = "Grandpa"),
        ShareMember(id = "member-6", name = "Uncle Ben"),
        ShareMember(id = "member-7", name = "Aunt Mary"),
        ShareMember(id = "member-8", name = "Cousin Tom"),
        ShareMember(id = "member-9", name = "Michael Brown"),
        ShareMember(id = "member-10", name = "Sarah Wilson"),
        ShareMember(id = "member-11", name = "Christopher Alexander Montgomery"),
    )
}

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class ShareLocationModule {
    @Binds
    abstract fun bindConnectedMembers(repository: FakeConnectedMembersRepository): ConnectedMembersRepository

    companion object {
        @Provides
        @DeviceZoneClock
        fun deviceZoneClock(clock: Clock): Clock = clock.withZone(ZoneId.systemDefault())
    }
}

@Qualifier
@Retention(AnnotationRetention.BINARY)
internal annotation class DeviceZoneClock
