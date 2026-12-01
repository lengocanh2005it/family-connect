package com.familyconnect.app.di

import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.api.share.ShareApiImpl
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.location.DataStoreShareSendModeStore
import com.familyconnect.app.core.location.ShareSendModeStore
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

    /** F29: the user picks fixed 30 s or adaptive sends in Settings → Context. */
    @Binds
    abstract fun bindShareSendModeStore(store: DataStoreShareSendModeStore): ShareSendModeStore

    @Binds
    abstract fun bindLocationFixSource(source: FusedLocationFixSource): LocationFixSource

    companion object {
        /** The fixed-mode send interval (F07), also used by Context. The adaptive mode uses [ShareSendModeStore]. */
        @Provides
        fun updatePolicy(): UpdatePolicy = FixedUpdatePolicy
    }
}
