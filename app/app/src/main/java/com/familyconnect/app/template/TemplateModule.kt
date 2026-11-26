package com.familyconnect.app.template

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
