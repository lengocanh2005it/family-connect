package com.familyconnect.app.di

import com.familyconnect.app.BuildConfig
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.ui.family.join.InviteLinkParser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.net.URI

/** App-wide so the activity that receives the link and the signed-in navigation share one pending code. */
@Module
@InstallIn(SingletonComponent::class)
internal object InviteLinkModule {
    @Provides
    fun inviteLinkParser(): InviteLinkParser = InviteLinkParser(InviteQrPayload(URI(BuildConfig.API_BASE_URL).host))
}
