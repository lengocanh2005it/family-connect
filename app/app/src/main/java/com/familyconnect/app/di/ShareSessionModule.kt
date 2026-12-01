package com.familyconnect.app.di

import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.api.share.ShareApiImpl
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.location.ShareSendMode
import com.familyconnect.app.core.location.UpdatePolicy
import com.familyconnect.app.repository.sharesessionrepository.ActiveShareStore
import com.familyconnect.app.repository.sharesessionrepository.CurrentProfileSource
import com.familyconnect.app.repository.sharesessionrepository.MeProfileSource
import com.familyconnect.app.repository.sharesessionrepository.DataStoreActiveShareStore
import com.familyconnect.app.repository.sharesessionrepository.FusedLocationFixSource
import com.familyconnect.app.repository.sharesessionrepository.LocationFixSource
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** App-wide so the map's Stop button and the share screen see the same active share. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class ShareSessionModule {
    @Binds
    abstract fun bindShareApi(api: ShareApiImpl): ShareApi

    @Binds
    abstract fun bindShareSessionRepository(repository: ShareSessionRepositoryImpl): ShareSessionRepository

    @Binds
    abstract fun bindActiveShareStore(store: DataStoreActiveShareStore): ActiveShareStore

    @Binds
    abstract fun bindCurrentProfileSource(source: MeProfileSource): CurrentProfileSource

    @Binds
    abstract fun bindLocationFixSource(source: FusedLocationFixSource): LocationFixSource

    companion object {
        /** The F07 send interval. The adaptive policy (W3-T7) replaces the fixed 30 s baseline here. */
        @Provides
        fun updatePolicy(): UpdatePolicy = FixedUpdatePolicy

        /** F29 flag: the fixed 30 s baseline stays the default. Set [ShareSendMode.ADAPTIVE] to try #100/#101. */
        @Provides
        fun shareSendMode(): ShareSendMode = ShareSendMode.FIXED_INTERVAL
    }
}
