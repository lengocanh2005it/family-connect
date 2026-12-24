package com.familyconnect.app.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import com.familyconnect.app.core.location.ProfileSharingControls
import com.familyconnect.app.core.network.AppUpdateRequiredState
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.familyconnect.app.core.realtime.RealtimeClient
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SignOutResult
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.ui.family.invite.parseInviteToken
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.components.AppToastContainer
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.navigation.AppNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import com.familyconnect.app.api.profile.OwnAvatar
import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.ui.common.components.LocalMemberAvatars
import com.familyconnect.app.ui.common.components.LocalMyUserId
import kotlinx.coroutines.flow.map

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var authSession: AuthSession
    @Inject internal lateinit var updateRequiredState: AppUpdateRequiredState
    @Inject internal lateinit var sharingControls: ProfileSharingControls
    @Inject lateinit var pendingInvites: PendingInviteStore
    @Inject internal lateinit var moments: MomentsRepository
    @Inject internal lateinit var realtime: RealtimeClient
    @Inject internal lateinit var cache: CacheDao
    @Inject internal lateinit var ownAvatar: OwnAvatar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleInviteIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK),
        )
        setContent {
            val sessionState by authSession.state.collectAsStateWithLifecycle()
            if (sessionState == SessionState.SignedIn) {
                DisposableEffect(Unit) {
                    onDispose {
                        if (!isChangingConfigurations) {
                            moments.clear()
                        }
                    }
                }
            }
            val signOutResult by authSession.signOutResult.collectAsStateWithLifecycle()
            val memberAvatars by remember {
                cache.memberAvatars().map { rows -> rows.associate { it.userId to it.avatarVersion } }
            }.collectAsStateWithLifecycle(emptyMap())
            val myUserId = remember(sessionState) {
                if (sessionState == SessionState.SignedIn) authSession.current()?.userId() else null
            }
            LaunchedEffect(myUserId) {
                if (myUserId != null) repeatOnLifecycle(Lifecycle.State.STARTED) { ownAvatar.refresh() }
            }
            val myAvatar by ownAvatar.current.collectAsStateWithLifecycle()
            val avatars = listOfNotNull(myAvatar?.takeIf { it.userId == myUserId })
                .associate { it.userId to it.avatarVersion } + memberAvatars
            FamilyConnectTheme {
                AppToastContainer {
                    SignOutResultToast(signOutResult, onShown = authSession::signOutResultShown)
                    CompositionLocalProvider(LocalMemberAvatars provides avatars, LocalMyUserId provides myUserId) {
                        AppNavHost(
                            state = sessionState,
                            onRetry = { authSession.retryRestore() },
                            pendingInvites = pendingInvites,
                            updateRequiredState = updateRequiredState,
                            onStopSharing = { sharingControls.stopAllSharing(false) },
                            onLogout = { authSession.signOut() },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInviteIntent(intent)
    }

    // Invite links only record the pending token; JoinFamilyViewModel consumes it once
    // the signed-in graph exists and previews before any claim.
    private fun handleInviteIntent(intent: Intent?) {
        val token = intent?.data?.toString()?.let(::parseInviteToken) ?: return
        lifecycleScope.launch { pendingInvites.save(token) }
    }

    // The realtime socket is open only while the app is on screen; reconnecting on return sends
    // "ready", and open screens refetch on it. A rotation keeps the socket.
    override fun onStart() {
        super.onStart()
        realtime.setForeground(true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) realtime.setForeground(false)
    }
}

@Composable
private fun SignOutResultToast(result: SignOutResult?, onShown: () -> Unit) {
    val toast = LocalAppToastState.current
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(result) {
        when (result) {
            null -> return@LaunchedEffect
            SignOutResult.Completed -> toast.show(
                context.getString(com.familyconnect.app.R.string.signout_completed),
                type = AppToastType.Success,
            )
            SignOutResult.ServerUnconfirmed -> toast.show(
                context.getString(com.familyconnect.app.R.string.signout_server_unconfirmed),
                type = AppToastType.Warning,
            )
            SignOutResult.LocalClearFailed -> toast.show(
                context.getString(com.familyconnect.app.R.string.signout_local_clear_failed),
                type = AppToastType.Error,
            )
        }
        onShown()
    }
}
