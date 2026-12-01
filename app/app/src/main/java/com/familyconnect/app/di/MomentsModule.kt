package com.familyconnect.app.di

import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.api.moments.MomentsApiImpl
import com.familyconnect.app.core.outbox.OutboxHandler
import com.familyconnect.app.repository.momentsrepository.MomentCommentHandler
import com.familyconnect.app.repository.momentsrepository.MomentPostHandler
import com.familyconnect.app.repository.momentsrepository.MomentsOutbox
import com.familyconnect.app.repository.momentsrepository.MomentsOutboxImpl
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class MomentsModule {
    @Binds
    abstract fun momentsApi(impl: MomentsApiImpl): MomentsApi

    @Binds
    abstract fun momentsRepository(impl: MomentsRepositoryImpl): MomentsRepository

    @Binds
    internal abstract fun momentsOutbox(impl: MomentsOutboxImpl): MomentsOutbox

    @Binds
    @IntoSet
    internal abstract fun momentCommentHandler(impl: MomentCommentHandler): OutboxHandler

    @Binds
    @IntoSet
    internal abstract fun momentPostHandler(impl: MomentPostHandler): OutboxHandler
}
