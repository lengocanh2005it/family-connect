package com.familyconnect.app.di

import com.familyconnect.app.repository.templaterepository.TemplateRepository
import com.familyconnect.app.repository.templaterepository.TemplateRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class TemplateModule {
    @Binds
    abstract fun bindRepository(repository: TemplateRepositoryImpl): TemplateRepository
}
