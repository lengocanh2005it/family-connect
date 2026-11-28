package com.familyconnect.app.di

import com.familyconnect.app.template.FakeTemplateRepository
import com.familyconnect.app.template.TemplateRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class TemplateModule {
    @Binds
    abstract fun bindRepository(repository: FakeTemplateRepository): TemplateRepository
}
